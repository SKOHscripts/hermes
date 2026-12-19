package com.skohscripts.hermes.core.forecast

import com.skohscripts.wip.holidays.Workdays
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.plus
import kotlin.math.round

/**
 * A release placed on the roadmap (forecast R25, R27): its bar goes from [start] to [end]; [windowCapacity] is what
 * the team delivers between the two, `null` when the release has no due date after its start; [excess] is what of
 * [remaining] goes beyond it, to carry over to [nextRelease].
 */
data class RoadmapRow(
    val release: String,
    val start: LocalDate,
    val end: LocalDate,
    val declaredStart: LocalDate?,
    val dueDate: LocalDate?,
    val projectedEnd: LocalDate?,
    val remaining: Int,
    val windowCapacity: Int?,
    val overloaded: Boolean,
    val excess: Int,
    val late: Boolean,
    val nextRelease: String?,
)

/** Two consecutive releases that run together for [days] (forecast R26). */
data class RoadmapOverlap(val release: String, val nextRelease: String, val days: Int)

/** The [days] without a release between two consecutive ones (forecast R26). */
data class RoadmapGap(val release: String, val nextRelease: String, val days: Int, val from: LocalDate, val to: LocalDate)

/** The releases on their shared axis, from [axisStart] to [axisEnd], with the first days of month in it (forecast R25). */
class Roadmap(
    val rows: List<RoadmapRow>,
    val overlaps: List<RoadmapOverlap>,
    val gaps: List<RoadmapGap>,
    val axisStart: LocalDate,
    val axisEnd: LocalDate,
    val months: List<LocalDate>,
) {
    /** Where [day] falls on the axis, from 0 to 100, to two decimals. */
    fun place(day: LocalDate): Double {
        val share = axisStart.daysUntil(day).toDouble() / maxOf(axisStart.daysUntil(axisEnd), 1)
        return round(share.coerceIn(0.0, 1.0) * 10_000) / 100
    }
}

/**
 * The roadmap on [today] of the [releases] that have a start or a due date and are not empty, for a team that
 * delivers [throughput] work items a week (forecast R25 to R27); `null` when none is placed.
 */
fun releaseRoadmap(releases: List<ReleaseSpan>, today: LocalDate, throughput: Double, holidays: Set<LocalDate> = emptySet()): Roadmap? {
    class Placed(val release: ReleaseSpan, val start: LocalDate, val end: LocalDate)
    val placed = releases.filter { !it.empty && (it.startDate != null || it.dueDate != null) }.map {
        // Without a declared start a release starts today, or on its due date when that day is past.
        val start = it.startDate ?: minOf(it.dueDate!!, today)
        Placed(it, start, it.dueDate ?: start)
    }.sortedWith(compareBy({ it.start }, { it.end }))
    if (placed.isEmpty()) return null

    val days = placed.flatMap { listOfNotNull(it.start, it.end, it.release.projectedEnd) } + today
    val axisStart = days.min()
    val axisEnd = days.max()
    val overlaps = mutableListOf<RoadmapOverlap>()
    val gaps = mutableListOf<RoadmapGap>()
    val rows = placed.mapIndexed { index, it ->
        val release = it.release
        val next = placed.getOrNull(index + 1)
        // The capacity of the whole window, its past part included, in working days.
        val capacity = release.dueDate?.takeIf { due -> due > it.start }?.let { due -> throughput * Workdays.businessDaysBetween(it.start, due, holidays) / WORKING_DAYS_PER_WEEK }
        if (next != null && next.start < it.end) overlaps += RoadmapOverlap(release.release, next.release.release, next.start.daysUntil(it.end))
        if (next != null && next.start > it.end) gaps += RoadmapGap(release.release, next.release.release, it.end.daysUntil(next.start), it.end, next.start)
        RoadmapRow(
            release.release, it.start, it.end, release.startDate, release.dueDate, release.projectedEnd, release.remaining,
            capacity?.let { round(it).toInt() }, capacity != null && release.remaining > capacity, capacity?.let { maxOf(0, round(release.remaining - it).toInt()) } ?: 0,
            release.projectedEnd != null && release.dueDate != null && release.projectedEnd > release.dueDate, next?.release?.release,
        )
    }
    val months = generateSequence(LocalDate(axisStart.year, axisStart.month, 1)) { it.plus(1, DateTimeUnit.MONTH) }.dropWhile { it < axisStart }.takeWhile { it <= axisEnd }.toList()
    return Roadmap(rows, overlaps, gaps, axisStart, axisEnd, months)
}
