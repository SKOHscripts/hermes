package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.forecast.Readiness
import com.skohscripts.hermes.core.learning.Change
import com.skohscripts.hermes.core.learning.ChanceWorth
import com.skohscripts.hermes.core.learning.CorrectedDates
import com.skohscripts.hermes.core.learning.DAYS_PER_WEEK
import com.skohscripts.hermes.core.learning.EndKind
import com.skohscripts.hermes.core.learning.ReleaseEnd
import com.skohscripts.hermes.core.learning.WORTH_RELEASES
import com.skohscripts.hermes.core.learning.WeekShare
import com.skohscripts.hermes.core.product.ItemRef
import java.util.Locale
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.FormMethod
import kotlinx.html.InputType
import kotlinx.html.button
import kotlinx.html.details
import kotlinx.html.form
import kotlinx.html.input
import kotlinx.html.label
import kotlinx.html.p
import kotlinx.html.role
import kotlinx.html.span
import kotlinx.html.summary
import kotlinx.html.svg
import kotlinx.html.unsafe

/**
 * What the address of the page of a release asks, as it was typed (machine-learning R48, R49): the chance to be done [by] a
 * day, and what the release becomes with another [due] date and [without] these work items.
 */
internal class Asked(val by: String? = null, val due: String? = null, private val without: List<String> = emptyList()) {
    val day: LocalDate? get() = by?.let(::typedDay)

    /** Whether the address holds a scenario, that changes something or not. */
    val whatIf: Boolean get() = due != null || without.isNotEmpty()

    /** Whether the due date of the scenario is no day; an empty field leaves the release its own. */
    val badDue: Boolean get() = !due.isNullOrBlank() && typedDay(due) == null

    /** Whether the address takes out the work item that the page names by this [value]. */
    fun takesOut(value: String): Boolean = value in without

    /** The due date that the address gives to the release of [row], when it is another one. */
    fun otherDue(row: Readiness): LocalDate? = due?.let(::typedDay)?.takeIf { it != row.dueDate }

    /** The change that the address asks of the release of [row], among the work items that are [left] in it; `null` when it changes nothing. */
    fun change(row: Readiness, left: List<Long>): Change? = if (badDue) null else Change(left.filter { takesOut("$it") }.toSet(), otherDue(row)).takeIf { it != Change() }
}

/** An [item] that remains in a release, in its workflow [state] (machine-learning R49): the page writes its [ref], and the address names it by its [value]. */
internal class Remaining(val item: WorkItem, val state: String?, val ref: ItemRef, val value: String)

/** What the panels "By when, really?" and "What if" read of a release, of one tracker or [ofProduct] (machine-learning R48, R49; product R67). */
internal interface Questioned {
    val row: Readiness
    val corrected: CorrectedDates?

    /** The share that ends each week, as far as the latest date of the page, and what the chance by the day asked was worth (machine-learning R48). */
    val weeks: List<WeekShare>
    val dayWorth: ChanceWorth?

    /** The end that the page reads first, and what it becomes under the change that the address asks (machine-learning R49). */
    val end: ReleaseEnd?
    val scenario: Scenario?

    /** The work items that remain, the least advanced first (machine-learning R49). */
    val left: List<Remaining>
    val ofProduct: Boolean get() = false
}

/** The share that ends each week, as far as the latest date that the page of the release of [row] gives (machine-learning R48). */
internal fun CorrectedDates.weeks(row: Readiness): List<WeekShare> = byWeek(listOfNotNull(p50, p85, row.forecastP50, row.forecastP85, row.dueDate).max())

/** A day that a person typed; `null` when it is not one. */
private fun typedDay(text: String): LocalDate? = runCatching { LocalDate.parse(text.trim()) }.getOrNull()

/** A form that asks the page again at [address], and opens on the panel [id] that holds it: nothing is kept (machine-learning R48). */
private fun FlowContent.question(address: String, id: String, content: kotlinx.html.FORM.() -> Unit) = form(action = "$address#$id", method = FormMethod.get) { content() }

/** The field of a day, named [name] in the address. */
private fun FlowContent.dayField(name: String, text: String, asked: String?) = p {
    label {
        +"$text "
        input(type = InputType.date, name = name) {
            asked?.let { value = it }
            // For the window of HERMES, whose engine shows a day as a text (desktop R10).
            placeholder = "YYYY-MM-DD"
        }
    }
}

private fun FlowContent.send(text: String) = p { button(type = ButtonType.submit) { +text } }

/** What HERMES answers to a question of the page, in one sentence. */
private fun FlowContent.answered(text: String) = p {
    role = "status"
    +text
}

private fun FlowContent.badDay() = p {
    role = "alert"
    +message("milestones.badDate")
}

/**
 * The panel "What if" of the release of [dashboard], at [address] (machine-learning R49): what the release becomes under the change that
 * the address [asked], in one sentence then beside what it is, and the form of a change. Nothing without a date to compare.
 */
internal fun FlowContent.whatIf(address: String, dashboard: Questioned, asked: Asked) {
    val now = dashboard.end ?: return
    val row = dashboard.row
    fold("what-if", message("whatIf.heading"), message("whatIf.holds"), open = asked.whatIf) {
        val scenario = dashboard.scenario
        when {
            asked.badDue -> badDay()
            scenario != null -> {
                answered(whatIfAnswer(now, scenario))
                compared(row, now, scenario, projected = !dashboard.ofProduct)
                note { +message(if (dashboard.ofProduct && now.kind == EndKind.FORECAST) "whatIf.reads.forecast.product" else "whatIf.reads.${now.kind.name.lowercase()}") }
            }
            asked.whatIf -> answered(message("whatIf.unchanged"))
        }
        question(address, "what-if") {
            dayField("due", message("milestones.dueDate"), asked.due?.takeIf { it.isNotBlank() } ?: row.dueDate?.toString())
            dataTable(
                listOf(
                    Column<Remaining>(message("whatIf.takeOut"), Kind.CHECK) { one ->
                        input(type = InputType.checkBox, name = "without") {
                            value = one.value
                            checked = asked.takesOut(one.value)
                            attributes["aria-label"] = message("whatIf.takeOut.one", "${one.ref}")
                        }
                    },
                    Column(message("backlog.column.item"), Kind.KEY) { one -> span(MONO) { linked("${one.ref}", one.item.webUrl) } },
                    Column(message("backlog.column.title"), Kind.MAIN) { one -> +one.item.title },
                    Column(message("backlog.column.state"), Kind.STATE, 2) { one -> if (one.state == null) absent() else valueChip(one.state) },
                ),
                dashboard.left, caption = message("whatIf.items"),
            )
            send(message("whatIf.compare"))
        }
        note { +message("whatIf.kept") }
    }
}

/** What a [scenario] changes to the end that is given [now], in one sentence (machine-learning R49). */
private fun whatIfAnswer(now: ReleaseEnd, scenario: Scenario): String {
    val taken = scenario.taken
    val said = when {
        scenario.due == null -> message("whatIf.without", taken)
        taken == 0 -> message("whatIf.due", "${scenario.due}")
        else -> message("whatIf.both", taken, "${scenario.due}")
    }
    val then = scenario.end ?: return "$said${colon()}${message("whatIf.nothing")}"
    val before = now.median
    val after = then.median
    val moved = when {
        // Another due date moves no date.
        taken == 0 -> null
        after == null -> message("whatIf.far")
        before == null -> message("whatIf.around", "$after")
        after < before -> message("whatIf.earlier", after.daysUntil(before))
        else -> message(if (then.kind == EndKind.CORRECTED) "whatIf.same.corrected" else "whatIf.same")
    }
    val chance = when {
        then.chance == null -> scenario.due?.let { due -> after?.let { if (it > due) message("whatIf.late", due.daysUntil(it)) else message("whatIf.inTime") } }
        now.chance == null -> message("whatIf.chance", "${then.chance}")
        then.chance == now.chance -> message("whatIf.chance.same", "${then.chance}")
        else -> message("whatIf.chance.instead", "${then.chance}", "${now.chance}")
    }
    return "$said${colon()}${listOfNotNull(moved, chance).joinToString(", ")}."
}

/** The figures of a release as it is, [now], beside those of the [scenario] (machine-learning R49), all of one kind; with its [projected] end, which a product release has not (product R67). */
private fun FlowContent.compared(row: Readiness, now: ReleaseEnd, scenario: Scenario, projected: Boolean) {
    val then = scenario.row
    // Without a cautious date, that of the throughput alone, the median is the projected end of the line above.
    val dates = when (now.kind) {
        EndKind.CORRECTED -> "corrected.figure.half" to "corrected.figure.cautious"
        EndKind.FORECAST -> "whatIf.median" to "dashboard.figure.cautious"
        EndKind.PROJECTED -> null
    }
    fun date(end: ReleaseEnd?, day: LocalDate?) = if (end == null) NO_VALUE else correctedDate(day)
    fun chance(end: ReleaseEnd?) = end?.chance?.let { message("readiness.percent", "$it") } ?: NO_VALUE
    val lines = listOfNotNull(
        Triple(message("whatIf.remaining"), "${row.remaining}", "${then.remaining}"),
        Triple(message("milestones.dueDate"), row.dueDate?.toString() ?: NO_VALUE, then.dueDate?.toString() ?: NO_VALUE).takeIf { scenario.due != null },
        Triple(message("readiness.projectedEnd"), row.projectedEnd?.toString() ?: NO_VALUE, then.projectedEnd?.toString() ?: NO_VALUE).takeIf { projected },
        dates?.let { Triple(message(it.first), date(now, now.median), date(scenario.end, scenario.end?.median)) },
        dates?.let { Triple(message(it.second), date(now, now.cautious), date(scenario.end, scenario.end?.cautious)) },
        Triple(message("whatIf.onTime"), chance(now), chance(scenario.end)).takeIf { now.chance != null || scenario.end?.chance != null },
    )
    dataTable(
        listOf(
            Column<Triple<String, String, String>>(message("whatIf.figure")) { (name) -> +name.replaceFirstChar(Char::uppercase) },
            Column(message("whatIf.now"), Kind.DATE) { (_, said) -> dated(said) },
            Column(message("whatIf.then"), Kind.DATE) { (_, _, said) -> dated(said) },
        ),
        lines, name = message("whatIf.heading"),
    )
}

/** A mark of the chart of the weeks: its [name] and its [day] stand beside a line of that [stroke]. */
private class Mark(val name: String, val day: LocalDate, val stroke: String)

/** The strokes of the marks: a due date as on the burn-up, dots for a current date, a full line for a corrected one. */
private const val DUE = "stroke-width=\"1\" stroke-dasharray=\"8 3 2 3\""
private const val CURRENT = "stroke-width=\"1\" stroke-dasharray=\"2 3\""
private const val CORRECTED = "stroke-width=\"2\""

/**
 * The panel "By when, really?" of the release of [dashboard], at [address] (machine-learning R48): the three dates of its
 * range, the chance to be done by the day that the address [asked], and the share that ends each week, drawn then in a folded table.
 */
internal fun FlowContent.byWhen(address: String, dashboard: Questioned, asked: Asked) {
    val dates = dashboard.corrected ?: return
    val row = dashboard.row
    fold("by-when", message("byWhen.heading"), message("byWhen.holds"), open = asked.by != null) {
        p {
            +when {
                dates.p50 == null -> message("byWhen.dates.far")
                dates.p85 == null -> message("byWhen.dates.half", "${dates.p10}", "${dates.p50}")
                else -> message("byWhen.dates", "${dates.p10}", "${dates.p50}", "${dates.p85}")
            }
        }
        val weeks = dashboard.weeks
        if (weeks.isEmpty()) return@fold empty(message(if (dashboard.ofProduct) "byWhen.young.product" else "byWhen.young"))
        question(address, "by-when") {
            dayField("by", message("byWhen.day"), asked.by)
            send(message("byWhen.ask"))
        }
        if (asked.by != null) asked.day?.let { answered(dayAnswer(dates, it, dashboard.dayWorth)) } ?: badDay()
        weekChart(
            row.release, weeks,
            listOfNotNull(
                row.dueDate?.let { Mark(message("byWhen.mark.due"), it, DUE) },
                row.forecastP50?.let { Mark("P50", it, CURRENT) }, row.forecastP85?.let { Mark("P85", it, CURRENT) },
                dates.p50?.let { Mark(message("byWhen.mark.corrected", "P50"), it, CORRECTED) }, dates.p85?.let { Mark(message("byWhen.mark.corrected", "P85"), it, CORRECTED) },
            ),
        )
        note { +listOfNotNull(message(if (dashboard.ofProduct) "byWhen.chart.product" else "byWhen.chart"), row.dueDate?.takeIf { it < weeks.first().from }?.let { message("byWhen.chart.past", "$it") }).joinToString(" ") }
        details {
            summary { +message("byWhen.table") }
            dataTable(
                listOf(
                    Column(message("byWhen.column.week"), Kind.DATE) { week -> dated(week.weeks.let { if (it == null) message("byWhen.later", "${week.from}") else if (it == 1) "${week.from}" else message("byWhen.weeks", "${week.from}", it) }) },
                    Column(message("byWhen.column.share"), Kind.NUMBER) { week -> +message("readiness.percent", "${week.share}") },
                    Column(message("byWhen.column.by"), Kind.NUMBER) { week -> +message("readiness.percent", "${week.by}") },
                ),
                weeks, name = message("byWhen.table"),
            )
        }
    }
}

/** The chance to be done by a [day] and what such chances were [worth] (machine-learning R48, R65), or why there is none. */
private fun dayAnswer(dates: CorrectedDates, day: LocalDate, worth: ChanceWorth?): String {
    if (worth == null) return message("byWhen.answer.none", "$day", "${dates.from}")
    val held = if (worth.releases < WORTH_RELEASES) message("byWhen.answer.few") else message("byWhen.answer.worth", worth.held, worth.releases, message("origin.third.${worth.third}"))
    return "${message("byWhen.answer", "${dates.chanceBy(day)}", "$day")} $held"
}

/** The lines of the chart of the weeks: one over the highest bar for its value, those of the bars, that of the days of the axis, and one for the name of each mark. */
private const val BAR_LINES = 7
private const val AXIS = BAR_LINES + 1
private const val CHART_LINES = AXIS + 6

/** Over this many bars, a phone has no room for their values, which the table gives. */
private const val WIDE_BARS = 10

/**
 * The share of the outcomes that end each week (machine-learning R48), a bar for each of [weeks] with its value over it, as high as
 * its share of the highest, and a line for each of [marks] that falls in them. Its places are percentages and not the units of a
 * drawing, so that its texts keep their size at every width.
 */
private fun FlowContent.weekChart(release: String, weeks: List<WeekShare>, marks: List<Mark>) = svg("weeks") {
    role = "img"
    val most = weeks.maxBy { it.share }
    attributes["aria-label"] = message("byWhen.chart.label", release, "${most.share}", "${most.from}")
    val slot = 100.0 / weeks.size
    val drawn = weeks.filter { it.weeks != null }
    fun line(count: Double) = "%.2f%%".format(Locale.ROOT, 100 * count / CHART_LINES)
    fun across(share: Double) = "%.2f%%".format(Locale.ROOT, share)
    fun height(week: WeekShare) = BAR_LINES.toDouble() * week.share / most.share
    unsafe {
        for ((index, week) in weeks.withIndex()) {
            if (week.share == 0) continue
            val height = height(week)
            // What ends later is no week: an empty bar.
            +"<rect${if (week.weeks == null) " class=\"later\"" else ""} x=\"${across(slot * (index + 0.1))}\" y=\"${line(AXIS - height)}\" width=\"${across(slot * 0.8)}\" height=\"${line(height)}\"/>"
        }
        +"<line x1=\"0\" y1=\"${line(AXIS.toDouble())}\" x2=\"100%\" y2=\"${line(AXIS.toDouble())}\" stroke=\"currentColor\" stroke-width=\"1\"/>"
        +"<text x=\"0\" y=\"${line(AXIS + 0.8)}\">${weeks.first().from}</text>"
        if (weeks.last().weeks == null) +"<text x=\"100%\" y=\"${line(AXIS + 0.8)}\" text-anchor=\"end\">${message("byWhen.chart.later")}</text>"
        val days = drawn.sumOf { it.weeks!! } * DAYS_PER_WEEK
        val placed = marks.map { it to weeks.first().from.daysUntil(it.day) }.filter { (_, day) -> day in 0 until days }.sortedByDescending { it.second }
            .mapIndexed { index, (mark, day) -> Triple(mark, slot * drawn.size * day / days, AXIS + 1.8 + index) }
        for ((mark, x, y) in placed) +"<line x1=\"${across(x)}\" y1=\"${line(0.5)}\" x2=\"${across(x)}\" y2=\"${line(y)}\" stroke=\"currentColor\" ${mark.stroke}/>"
        // The texts after the lines, which their ground covers.
        for ((index, week) in weeks.withIndex()) {
            if (week.share > 0) +"<text${if (weeks.size > WIDE_BARS) " class=\"value\"" else ""} x=\"${across(slot * (index + 0.5))}\" y=\"${line(AXIS - height(week) - 0.25)}\" text-anchor=\"middle\">${week.share}</text>"
        }
        // On the side of its line where the chart has more room.
        for ((mark, x, y) in placed) +"<text x=\"${across(x)}\" dx=\"${if (x > 50) -4 else 4}\" y=\"${line(y)}\"${if (x > 50) " text-anchor=\"end\"" else ""}>${mark.name} ${mark.day}</text>"
    }
}
