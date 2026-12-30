package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.forecast.Readiness
import com.skohscripts.hermes.core.learning.Drift
import com.skohscripts.hermes.core.learning.Move
import com.skohscripts.hermes.core.learning.Moved
import com.skohscripts.hermes.core.product.ItemRef
import com.skohscripts.hermes.core.profile.Part
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.html.FlowContent
import kotlinx.html.FlowOrPhrasingContent
import kotlinx.html.ThScope
import kotlinx.html.a
import kotlinx.html.h2
import kotlinx.html.id
import kotlinx.html.li
import kotlinx.html.p
import kotlinx.html.section
import kotlinx.html.span
import kotlinx.html.tbody
import kotlinx.html.td
import kotlinx.html.th
import kotlinx.html.thead
import kotlinx.html.tr
import kotlinx.html.ul

/** The lines of what moved, and the work items that one names (machine-learning R50). */
private const val MOVED_LINES = 5
private const val MOVED_NAMED = 3

/** What an end that recedes over 4 weeks was worth on public projects (machine-learning § Measures): the projects, then the releases of 100 that took longer than half of those of their project, with it and without. Measured once, on 2026-12-30. */
private val RECEDING = listOf(51, 55, 38)

/**
 * What moved since a [day] (machine-learning R50): its [lines] with the tracker of each, the ones that matter most first, and what is
 * said of the comparison under them, [notes]. Without a day to compare with, [day] is `null`.
 */
internal class WhatMoved(val day: LocalDate?, val lines: List<Pair<Reached, Moved>>, val notes: List<String>, val dated: Boolean)

/** The day that the home page is [asked] to compare with (skeleton R35), `null` for last time. */
internal fun movedSince(asked: String?, today: LocalDate): LocalDate? = when (asked) {
    "friday" -> today.minus((today.dayOfWeek.isoDayNumber + 1) % 7 + 1, DateTimeUnit.DAY)
    "week" -> today.minus(7, DateTimeUnit.DAY)
    else -> null
}

/**
 * What moved on the [trackers] since the last day they recorded on or before the one [asked], or since the one before the last without it, up to
 * a day [until] when the period is over; what the [viewer] may read of it (skeleton R37). `null` when nothing is recorded, and on a shared view.
 */
internal fun whatMoved(trackers: List<Reached>, viewer: Viewer?, asked: LocalDate?, until: LocalDate? = null): WhatMoved? {
    // The same right opens "Releases" and "To do" (roles-permissions R11).
    if (viewer?.shared == true || !viewer.mayRead("/milestones")) return null
    val kept = trackers.mapNotNull { one -> one.record?.timeline?.let { one to it } }.ifEmpty { return null }
    val days = kept.mapNotNull { (one, time) -> 
        // Nothing recorded in a period that is over: what moved then is not known.
        val day = if (until == null) time.dayFor(asked?.toString()) else time.days.lastOrNull { it <= "$until" }?.takeIf { it > "$asked" }?.let { time.dayFor("$asked", it) }
        day?.let { Triple(one, time, it) }
    }
    if (days.isEmpty()) return if (until == null && kept.any { it.second.starts }) WhatMoved(null, emptyList(), emptyList(), dated = false) else null
    val lines = days.flatMap { (one, time, day) ->
        val holidays = one.profile.holidays(LocalDate.parse(day))
        val parts = one.profile.deliveryTracker.parts
        (if (until == null) time.moved(day, holidays = holidays) else time.moved(day, "$until", holidays)).filter {
            (if (it.release == null) Part.QUEUES else Part.RELEASES) in parts
        }.map { one to it }
    }.sortedWith(compareBy(Moved.RANK) { it.second })
    val since = days.maxOf { it.third }
    val otherwise = days.filter { (_, time, day) -> time.since > day }
    val notes = days.filter { it.third != since }.map { (one, _, day) -> message("moved.otherDay", one.name.orEmpty(), day) } + listOfNotNull(otherwise.maxOfOrNull { it.second.since }?.let { message("moved.otherwise", it) })
    return WhatMoved(LocalDate.parse(since), lines, notes, dated = otherwise.isEmpty())
}

/** The card of what [moved] (skeleton R35, weekly-report R7), with the [choice] of the day on the home page: the word of its address, empty for last time. */
internal fun FlowContent.movedCard(moved: WhatMoved, choice: String? = null) = section("card") {
    id = "moved"
    h2 { +(moved.day?.let { message("moved.heading", weekday(it), "$it") } ?: message("moved.heading.first")) }
    if (moved.day == null) {
        p { +message("moved.first") }
        return@section
    }
    if (moved.lines.isEmpty()) p { +message(if (moved.dated) "moved.nothing" else "moved.nothing.items") } else ul {
        for ((of, one) in moved.lines.take(MOVED_LINES)) li { moved(of, one) }
        if (moved.lines.size > MOVED_LINES) li { +message("moved.more", moved.lines.size - MOVED_LINES) }
    }
    for (note in moved.notes) note { +note }
    if (choice != null) p(SECONDARY) {
        +message("moved.since")
        for ((index, word) in listOf("", "friday", "week").withIndex()) {
            +if (index == 0) " " else " · "
            val name = message("moved.since.${word.ifEmpty { "last" }}")
            if (word == choice) +name else a(href = if (word.isEmpty()) "/" else "/?since=$word") { +name }
        }
    }
}

/** One line of what moved [of] a tracker, which leads to its page (machine-learning R50). */
private fun FlowOrPhrasingContent.moved(of: Reached, one: Moved) {
    val release = one.release
    if (release == null) {
        val more = one.items.size - MOVED_NAMED
        val named = one.items.take(MOVED_NAMED).joinToString(", ") { "${ItemRef(of.name, it)}" } + if (more > 0) " " + message("insights.andMore", more) else ""
        val key = "moved.${one.move.name.lowercase()}"
        return naming(message(key, HERE, named)) { a(href = "/to-do") { +message("$key.count", one.items.size) } }
    }
    val put = if (one.due != one.dueBefore && one.move in setOf(Move.MISSED, Move.HELD)) ".due" else ""
    val scope = when {
        one.left == 0 -> message("moved.in", one.entered)
        one.entered == 0 -> message("moved.out", one.left)
        else -> message("moved.both", one.entered, "${one.left}")
    }.takeIf { one.entered + one.left > 0 }
    val says = if (one.move == Move.SCOPE) message("moved.scope", HERE, scope.orEmpty())
    else listOfNotNull(message("moved.${one.move.name.lowercase()}$put", HERE, "${one.from}", "${one.to}", "${one.days}", "${one.due}", "${one.dueBefore}"), scope?.let { "$it." }).joinToString(" ")
    naming(says) { a(href = releaseAddress(release, of.name)) { +of.named(release) } }
}

/** The [drift] of a release, on its page (machine-learning R50): how far its cautious date moved, whether it recedes, then its dates week after week. */
internal fun FlowContent.driftBlock(drift: Drift) {
    h2 { +message("drift.heading") }
    val weeks = (drift.weeks.first().day.daysUntil(drift.weeks.last().day) + 3) / 7
    drift.days?.let { days -> p { +if (days == 0) message("drift.still", weeks) else message(if (days > 0) "drift.later" else "drift.earlier", weeks, maxOf(days, -days)) } }
    if (drift.recedes) {
        p { naming(message("drift.recedes", HERE)) { a(href = "#what-if") { +message("whatIf.heading") } } }
        if (drift.whole) note { +message("drift.worth", *RECEDING.toTypedArray()) }
    }
    val dues = drift.weeks.map { it.due }.distinct()
    dues.singleOrNull()?.let { p { +message("drift.due.stayed", "$it") } }
    val (median, cautious) = if (drift.corrected) "corrected.figure.half" to "corrected.figure.cautious" else "drift.median" to "dashboard.figure.cautious"
    cardTable(message("drift.heading"), captioned = false) {
        thead { tr { for (column in listOfNotNull("drift.day", median, cautious, "drift.due".takeIf { dues.size > 1 })) th(ThScope.col) { +message(column).replaceFirstChar(Char::uppercase) } } }
        tbody {
            for (week in drift.weeks) tr { for (day in listOf(week.day, week.median, week.cautious) + if (dues.size > 1) listOf(week.due) else emptyList()) td { if (day == null) +NO_VALUE else span(MONO) { +"$day" } } }
        }
    }
}
