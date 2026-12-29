package com.skohscripts.hermes.core.queues

import com.skohscripts.hermes.core.forecast.oneDecimal
import com.skohscripts.hermes.core.themes.ThemeRules
import com.skohscripts.hermes.core.themes.processingOrder

/** The items of a release that bear the same leaf [themes], in the order of the plan (work-queues R36). */
data class ThemeGroup(val themes: List<String>, val items: List<Long>)

/**
 * A release of the plan by release, `null` standing for the items without one (work-queues R36, R37): [count] open
 * items, of which [remaining] are not in a near-final state. A release with a [dueDate], `YYYY-MM-DD`, has its
 * [weeksLeft] and, while a week is left, the [neededRate] in work items a week, which counts what remains in the
 * releases due before it.
 */
data class ReleaseLoad(
    val release: String?,
    val dueDate: String?,
    val count: Int,
    val remaining: Int,
    val weeksLeft: Double?,
    val overdue: Boolean,
    val neededRate: Double?,
    val aboveThroughput: Boolean,
    val groups: List<ThemeGroup>,
)

/** The open items by release (work-queues R36), with the work items each one still waits for (R9). */
data class ReleasePlan(val total: Int, val releases: List<ReleaseLoad>, val openBlockers: Map<Long, List<Long>>)

/** The [themes] that none of the others continues after the [separator], by name (work-queues R36). */
fun leafThemes(themes: List<String>, separator: String): List<String> =
    themes.distinct().filter { theme -> themes.none { it.startsWith(theme + separator) } }.sorted()

/**
 * The plan of [items] by release (work-queues R36, R37): the open items in the order to handle them (themes R7),
 * grouped by release then by leaf themes, and the load of each dated release against [throughput], the work items
 * the team does a week, on [today], `YYYY-MM-DD`.
 */
fun releasePlan(items: List<PlanItem>, rules: ThemeRules, throughput: Double, today: String): ReleasePlan {
    val ordering = Ordering(items, QueueRules(nearFinalStates = rules.nearFinalStates, dueSoonDays = 0), today, 0)
    // The ordering refused a today that is not a day.
    val day = epochDay(today)!!
    // The releases in the order of their first item: groupBy keeps it. What a label leaves out of "To do" is in none (work-queues R42).
    val byRelease = processingOrder(ordering) { rules }.filter { it !in ordering.leftOut }.map(ordering.open::getValue).groupBy { it.release }
    val due = byRelease.mapValues { (release, own) -> own.first().releaseDue?.take(10)?.takeIf { release != null && epochDay(it) != null } }
    val remaining = byRelease.mapValues { (_, own) -> own.count { !rules.nearFinal(it.workflowState) } }
    // The rate accumulates in the order of the due dates; the sort is stable, so the plan orders the releases of one day.
    val cumulative = mutableMapOf<String?, Int>()
    var left = 0
    for (release in due.filterValues { it != null }.entries.sortedBy { it.value }.map { it.key }) {
        left += remaining.getValue(release)
        cumulative[release] = left
    }
    val releases = byRelease.map { (release, own) ->
        val dueDay = epochDay(due.getValue(release))
        val weeksLeft = dueDay?.let { oneDecimal((it - day) / 7.0) }
        val overdue = dueDay != null && dueDay < day
        val neededRate = weeksLeft?.takeIf { it > 0 }?.let { oneDecimal(cumulative.getValue(release) / it) }
        ReleaseLoad(
            release, due.getValue(release), own.size, remaining.getValue(release), weeksLeft, overdue, neededRate,
            aboveThroughput = overdue || (neededRate != null && neededRate > throughput),
            groups = own.groupBy { leafThemes(it.themes, rules.separator) }.map { (themes, group) -> ThemeGroup(themes, group.map { it.id }) },
        )
    }
    return ReleasePlan(byRelease.values.sumOf { it.size }, releases, ordering.open.keys.associateWith(ordering::openBlockers))
}
