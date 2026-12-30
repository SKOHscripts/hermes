package com.skohscripts.hermes.core.product

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.forecast.leadDays
import kotlin.math.ceil

/** Under three closed work items, a sentence about them says nothing (machine-learning R30). */
private const val TOLD_FROM = 3

/** How many days a closed work item took, from its creation; `null` for an open one, or when a day is not known. */
fun daysTaken(item: WorkItem): Double? = if (item.state == WorkItemState.CLOSED) leadDays(item.createdAt, item.closedAt) else null

/** The unit of a [TimeTaken]: its [days], and up to how many days it serves. */
enum class TimeUnit(val days: Int, internal val upTo: Int) { DAYS(1, 14), WEEKS(7, 182), MONTHS(30, Int.MAX_VALUE) }

/** How long closed work items took, as a fact: [count] of the [of] took [from] to [to] of the [unit] from their creation to their closing. */
data class TimeTaken(val count: Int, val of: Int, val from: Int, val to: Int, val unit: TimeUnit)

/**
 * The shortest time that holds four in five of the closed ones of these [items], in whole units, with those that it holds once rounded; `null` under
 * three of them (machine-learning § Similar work, and the same title).
 */
fun timeTaken(items: List<WorkItem>): TimeTaken? {
    val days = items.mapNotNull(::daysTaken).sorted()
    if (days.size < TOLD_FROM) return null
    val most = days.windowed((days.size * 4 + 4) / 5).minBy { it.last() - it.first() }
    val unit = TimeUnit.entries.first { most.last() <= it.upTo }
    val from = (most.first() / unit.days).toInt()
    val to = maxOf(from + 1, ceil(most.last() / unit.days).toInt())
    return TimeTaken(days.count { it >= from * unit.days && it <= to * unit.days }, days.size, from, to, unit)
}
