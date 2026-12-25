package com.skohscripts.hermes.core.learning

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus

/**
 * The days whose automatic copy of the learning base is kept (machine-learning R42), among the [days] that have a
 * copy, each `YYYY-MM-DD`: the [keepDays] most recent ones, and the first of each of the [keepWeeks] most recent
 * weeks that have a copy, a week starting on Monday. Days and weeks without a copy do not count: a month without a
 * refresh takes no copy away.
 */
fun copiesToKeep(days: Collection<String>, keepDays: Int, keepWeeks: Int): Set<String> {
    val sorted = days.distinct().sorted()
    val firstOfWeeks = sorted.groupBy(::mondayOf).entries.sortedBy { it.key }.takeLast(keepWeeks).map { it.value.first() }
    return (sorted.takeLast(keepDays) + firstOfWeeks).toSet()
}

/**
 * Whether the copy of [day] is to be written, given the [days] that have one (machine-learning R42): the day has
 * none yet, and its copy would be kept.
 */
fun copyIsDue(days: Collection<String>, day: String, keepDays: Int, keepWeeks: Int): Boolean =
    day !in days && day in copiesToKeep(days + day, keepDays, keepWeeks)

private fun mondayOf(day: String): String = LocalDate.parse(day).let { it.minus(it.dayOfWeek.isoDayNumber - 1, DateTimeUnit.DAY) }.toString()
