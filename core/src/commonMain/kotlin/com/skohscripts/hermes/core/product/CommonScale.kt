package com.skohscripts.hermes.core.product

import com.skohscripts.hermes.core.queues.PlanSource

/** The bits of a [planKey] that hold the number of the work item: more than any tracker counts. */
private const val NUMBER_BITS = 40

/**
 * What stands for the work item [number] of the tracker at [place], from 0, in a plan of several trackers (product R45): the planner
 * settles a tie by the lowest, so by the order of the trackers, then by number. Those of the first tracker are their own numbers.
 */
fun planKey(place: Int, number: Long): Long = (place.toLong() shl NUMBER_BITS) + number

/** The place of the tracker of the work item that [key] stands for. */
fun placeOf(key: Long): Int = (key shr NUMBER_BITS).toInt()

/** The number of the work item that [key] stands for, in its tracker. */
fun numberOf(key: Long): Long = key - planKey(placeOf(key), 0)

/**
 * The [sources] of one list, on one scale (product R13 to R15, R45): each priority becomes its rank, each number a [planKey], and a
 * blocker of another tracker that the list holds a blocker like those of its own. One source alone stays as it is.
 */
fun onCommonScale(sources: List<PlanSource>): List<PlanSource> {
    if (sources.size < 2) return sources
    val listed = sources.flatMapIndexed { place, source -> source.items.map { ItemRef(source.name, it.id) to planKey(place, it.id) } }.toMap()
    return sources.mapIndexed { place, source ->
        source.copy(
            items = source.items.map { item ->
                val (here, away) = item.blockedElsewhere.partition { it.ref in listed }
                item.copy(
                    id = planKey(place, item.id),
                    priority = item.priority?.let { level -> source.ranks.getOrElse(level - 1) { level } },
                    blockedBy = item.blockedBy.map { planKey(place, it) } + here.map { listed.getValue(it.ref!!) },
                    blockedElsewhere = away,
                    // The planner finds by itself what an item unblocks in the list.
                    unblocksElsewhere = item.unblocksElsewhere.filter { it.ref !in listed },
                )
            },
        )
    }
}
