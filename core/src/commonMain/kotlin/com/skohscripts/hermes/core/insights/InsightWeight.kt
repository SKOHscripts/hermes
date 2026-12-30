package com.skohscripts.hermes.core.insights

/** From this many points of chance, what a suggestion changes comes before everything else (insights R5). */
private const val POINTS = 5

/** The points that the suggestion adds to the chance of a release to hold its due date, by the same trials with it and without it (insights R5): that of its cautious date is [LIKELY]. */
private val Insight.points: Int get() = release?.let { maxOf(it.then, if (it.date == null) 0 else LIKELY) - it.chance } ?: 0

/**
 * The [insights], the heaviest first (insights R5): those that change the chance of a release, then the others by the open work items that they
 * concern; at equal weight, by kind, then as they come. Of the subjects that rise, and of those that take longer, the heaviest alone has its place there, the next ones after all.
 */
fun byWeight(insights: List<Insight>): List<Insight> {
    val said = mutableSetOf<Fact>()
    return insights.sortedWith(compareByDescending<Insight> { one -> one.points.takeIf { it >= POINTS } ?: 0 }.thenByDescending { it.concerned }.thenBy { it.fact })
        .partition { it.trend?.subject == null || said.add(it.fact) }.let { (first, next) -> first + next }
}
