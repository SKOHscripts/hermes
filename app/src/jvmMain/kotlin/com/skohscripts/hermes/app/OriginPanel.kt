package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.forecast.FORECAST_SEED
import com.skohscripts.hermes.core.forecast.FORECAST_TRIALS
import com.skohscripts.hermes.core.forecast.MIN_ACTIVE_WEEKS
import com.skohscripts.hermes.core.forecast.MIN_COST_SAMPLES
import com.skohscripts.hermes.core.forecast.Readiness
import com.skohscripts.hermes.core.learning.BaseProject
import com.skohscripts.hermes.core.learning.ChanceWorth
import com.skohscripts.hermes.core.learning.CorrectedDates
import com.skohscripts.hermes.core.learning.Correction
import com.skohscripts.hermes.core.learning.DAYS_PER_WEEK
import com.skohscripts.hermes.core.learning.FEW_RELEASES
import com.skohscripts.hermes.core.learning.MIN_OPEN
import com.skohscripts.hermes.core.learning.NotKnown
import com.skohscripts.hermes.core.learning.OTHERS_WEIGHT
import com.skohscripts.hermes.core.learning.Origin
import com.skohscripts.hermes.core.learning.Past
import com.skohscripts.hermes.core.learning.ReleaseFigure
import com.skohscripts.hermes.core.learning.Standing
import com.skohscripts.hermes.core.learning.WORTH_RELEASES
import com.skohscripts.hermes.core.learning.additions
import com.skohscripts.hermes.core.learning.chanceWorth
import com.skohscripts.hermes.core.learning.origins
import kotlin.math.roundToInt
import kotlinx.datetime.LocalDate
import kotlinx.html.DL
import kotlinx.html.FlowContent
import kotlinx.html.a
import kotlinx.html.dd
import kotlinx.html.div
import kotlinx.html.dl
import kotlinx.html.dt
import kotlinx.html.h3
import kotlinx.html.p

/**
 * What a page knows of the past of the releases of a project (machine-learning R64 to R66): the [project] in the base,
 * `null` when nothing records it, and what the replay of the base gave, `null` while the first one runs. [ofProduct], it is the
 * past of the product releases, and the page says so (product R35).
 */
internal class Learned(val project: BaseProject?, val replayed: Replayed?, val ofProduct: Boolean = false, private val trained: Trained? = null) {
    /** The message [key] of a sentence about the past of the project, or about that of the product. */
    fun said(key: String) = if (ofProduct) "$key.product" else key

    /** The corrected dates of the release of [row] among [releases]; `null` without a record, a replay or a forecast. */
    fun corrected(releases: Releases, row: Readiness): CorrectedDates? = if (project == null || replayed == null) null else releases.corrected(row, replayed.past, project)

    /** What the release of [row] will probably gain from [today] on (machine-learning R27); `null` with learning off, before its first training, and for a release that is over or has too little left to do for the replay to judge it. */
    fun added(row: Readiness, today: LocalDate): ToBeAdded? {
        if (trained == null || replayed == null || row.remaining < MIN_OPEN || row.milestone?.open == false) return null
        val own = replayed.past.releases.filter { it.project == project }
        return ToBeAdded(additions(own, today, row.release, row.remaining), own.count { it.end < today && it.title != row.release }, trained)
    }

    /** What the page says of the corrected dates: what their [correction] rests on, with what may still move them, or that they are still to come when it has a [forecast]. A page that says how far the history of the project was read has it [saidOfOwn]. */
    fun sentence(correction: Correction?, forecast: Boolean, saidOfOwn: Boolean = false): String? = when {
        correction != null -> listOfNotNull(correctionText(correction, replayed?.names.orEmpty(), ::said), replayed?.awaits(project!!, saidOfOwn)).joinToString(" ")
        project != null && replayed == null && forecast -> message("corrected.reading")
        else -> null
    }
}

/** What a page of [viewer] shows of what the [record] learned: nothing on a shared page (machine-learning R64, R66). */
internal fun learned(record: Record?, viewer: Viewer?): Learned? = if (viewer?.shared == true) null else Learned(record?.project, record?.past, trained = record?.trained)

/** What a correction rests on: the releases of the project, those of the other trackers of its product, by their [names] (product R42), those of the others, counted and never named, and the public projects (machine-learning R64). */
internal fun correctionText(correction: Correction, names: Map<BaseProject, String>, said: (String) -> String = { it }): String {
    val near = correction.product.map { (project, releases) -> "${names[project] ?: project.project}${colon()}$releases" }.sorted().joinToString(", ")
    val ofProduct = correction.product.values.sum()
    val read = when {
        correction.shipped -> message(said("corrected.shipped"))
        ofProduct > 0 && correction.others == 0 -> message("corrected.near", correction.own, ofProduct, near)
        ofProduct > 0 -> message("corrected.near.base", correction.own, ofProduct, near, correction.others, correction.projects, correction.trackers)
        correction.others == 0 -> message(said("corrected.own"), correction.own)
        else -> message(said("corrected.base"), correction.own, correction.others, correction.projects, correction.trackers)
    }
    val beside = if (correction.shipped || correction.shippedReleases == 0) null else message("corrected.public", correction.shippedReleases)
    return listOfNotNull(read, beside, if (correction.own == 0) message(said("corrected.young")) else null).joinToString(" ")
}

/** Whose history is still to be read before the dates of [project] move for the last time (product R37), but its own when the page has it [saidOfOwn]; `null` when they wait for none. */
internal fun Replayed.awaits(project: BaseProject, saidOfOwn: Boolean = false): String? =
    past.reading.awaited(project).filterNot { saidOfOwn && it == project }.ifEmpty { null }?.let { message("corrected.awaits", it.map { one -> names[one] ?: one.project }.sorted().joinToString(", ")) }

/** A corrected [date], or that it is beyond the horizon of the forecasts (machine-learning R64). */
internal fun correctedDate(date: LocalDate?): String = date?.toString() ?: message("corrected.far")

/** The [corrected] figures of the release of [row], in a row of their own under the current ones (machine-learning R64), with what the [past] that [project] reads says of the chance (R65). */
internal fun FlowContent.correctedFigures(row: Readiness, corrected: CorrectedDates, past: Past, project: BaseProject, onTime: String = message("readiness.onTime"), percent: String = "readiness.percent") = dl("figures") {
    dateFigure("corrected.figure.half", row, corrected.p50, message("corrected.far"), onTime)
    dateFigure("corrected.figure.cautious", row, corrected.p85, message("corrected.far"), onTime)
    corrected.chance?.let { chance ->
        val worth = chanceWorth(row, corrected, past, project)
        val note = worth?.let { if (it.releases < WORTH_RELEASES) message("corrected.chance.few") else message("corrected.chance.worth", it.held, it.releases, message("origin.third.${it.third}")) }
        figure(message("corrected.figure.chance", "${row.dueDate}"), message(percent, "$chance"), note)
    }
}

private const val DAYS_PER_MONTH = 30

private fun factor(value: Double) = decimal(value)

/** Where a release is [standing], in words, with the days that such a release usually takes (machine-learning R66). */
private fun standingText(standing: Standing): String {
    val started = when (val age = standing.age) {
        null -> message("origin.started.unknown")
        0 -> message("origin.started.now")
        in 1..<14 -> message("origin.started", message("readiness.daysPast", age))
        in 14..<60 -> message("origin.started", message("origin.started.weeks", age / DAYS_PER_WEEK))
        else -> message("origin.started", message("origin.started.months", age / DAYS_PER_MONTH))
    }
    return message("origin.method.corrected_dates.days", standing.open, started, "${standing.finished}", maxOf(1, standing.counts.roundToInt()))
}

/** How often a figure was right here, a sentence for each of its dates or for its chance (machine-learning R45, R65, R66). */
private fun rightText(origin: Origin, learned: Learned): List<String> {
    origin.chance?.let { worth -> return listOf(chanceText(worth)) }
    if (origin.dates.isEmpty()) return listOf(message(if (learned.project == null) learned.said("origin.right.off") else if (learned.replayed == null) "corrected.reading" else learned.said("origin.right.none")))
    val held = origin.dates.mapIndexed { index, worth -> message("origin.right.${origin.figure.name.lowercase()}.$index", worth.held, worth.releases) }
    // The error is that of the date that half should hold: a cautious one is far on purpose, and a chance has none (R45).
    val error = origin.dates.first().takeIf { origin.figure != ReleaseFigure.CHANCE }?.let { message("origin.right.error", "${it.error}", "${it.errorP85}") }
    return listOf(listOfNotNull(held.first(), error).joinToString(" ")) + held.drop(1)
}

private fun chanceText(worth: ChanceWorth) =
    if (worth.releases < WORTH_RELEASES) message("origin.right.worth.few", worth.releases) else message("origin.right.worth", worth.releases, message("origin.third.${worth.third}"), worth.held)

/** What the releases of the others weigh once they are more than their bound, those of the product first (product R37); `null` under it. */
private fun othersText(correction: Correction, learned: Learned): String? = when {
    correction.product.isNotEmpty() && correction.beside >= OTHERS_WEIGHT -> message("origin.data.others.near", "$OTHERS_WEIGHT")
    correction.others > OTHERS_WEIGHT -> message(learned.said("origin.data.others"), "$OTHERS_WEIGHT")
    else -> null
}

/** Why a tracker of the product learns alone (product R39, R42); `null` for a [project] that learns from the others. */
private fun aloneText(past: Past, project: BaseProject?): String? =
    past.brought[project]?.takeIf { project in past.reading.alone }?.let { message("origin.data.alone", -it.scores!!.closer, it.releases) }

/** One of the four lines of a figure in the panel (machine-learning R66). */
internal fun DL.line(name: String, sentences: List<String>) = div {
    this@line.dt { +message("origin.$name") }
    this@line.dd { for (sentence in sentences) p { +sentence } }
}

/**
 * The panel "Where this comes from" (machine-learning R66), closed when the page opens: for each of the [figures] of the
 * page, its method, its data, how often it was right here and what it does not know. [one] is the only release of the
 * page with its corrected dates: the panel then says where it stands; [added] is what it will probably gain, when
 * the page says it. [tracker] names that of the panel.
 * For a product release, [byTracker] says what the trials draw from in each one, in place of the [releases] of a project (product R42).
 */
internal fun FlowContent.originPanel(
    releases: Releases?, learned: Learned, figures: List<ReleaseFigure>, correction: Correction?, one: Pair<Readiness, CorrectedDates>? = null, tracker: String? = null, byTracker: List<String> = emptyList(),
    added: ToBeAdded? = null,
) {
    if (figures.isEmpty() && added == null) return
    val replayed = learned.replayed
    val chance = one?.let { (row, corrected) -> replayed?.let { chanceWorth(row, corrected, it.past, learned.project!!) } }
    val origins = origins(figures, replayed?.past, learned.project ?: BaseProject("", ""), correction?.own == 0, waiting = replayed != null && learned.project in replayed.waits, chance)
    val weeks = if (releases == null) byTracker else listOfNotNull(
        message("origin.data.weeks", "${releases.sampleWeeks}", "${releases.activeWeeks}"),
        message("readiness.unreliable", "$MIN_ACTIVE_WEEKS").takeIf { releases.activeWeeks < MIN_ACTIVE_WEEKS },
    )
    fold("origin", message("origin.heading"), message("origin.holds"), tracker = tracker) {
        for (origin in origins) {
            h3 { +message("origin.figure.${origin.figure.name.lowercase()}") }
            dl("origin") {
                line(
                    "method",
                    when (origin.figure) {
                        ReleaseFigure.PROJECTED_END -> listOfNotNull(
                            message("origin.method.projected_end"), releases?.costs?.let { message("readiness.costs.${it.source.name.lowercase()}", "$MIN_COST_SAMPLES") },
                        )
                        ReleaseFigure.FORECAST -> listOf(message(learned.said("origin.method.forecast"), "$FORECAST_TRIALS", "$FORECAST_SEED"))
                        ReleaseFigure.CORRECTED_DATES -> listOfNotNull(
                            message("origin.method.corrected_dates", factor(correction!!.half), factor(correction.cautious)), one?.let { standingText(it.second.standing) }, if (learned.ofProduct) message("origin.method.corrected_dates.parts") else null, message("origin.method.corrected_dates.whatIf"),
                        )
                        ReleaseFigure.CHANCE, ReleaseFigure.CORRECTED_CHANCE -> listOf(message("origin.method.${origin.figure.name.lowercase()}"))
                    },
                )
                line(
                    "data",
                    when (origin.figure) {
                        ReleaseFigure.PROJECTED_END -> listOfNotNull(releases?.throughput?.let(::throughputText))
                        ReleaseFigure.FORECAST, ReleaseFigure.CHANCE -> weeks
                        ReleaseFigure.CORRECTED_DATES, ReleaseFigure.CORRECTED_CHANCE ->
                            listOfNotNull(correctionText(correction!!, replayed?.names.orEmpty(), learned::said), othersText(correction, learned), replayed?.past?.let { aloneText(it, learned.project) })
                    },
                )
                line("right", rightText(origin, learned))
                val unproved = if (learned.ofProduct && (origin.figure == ReleaseFigure.CORRECTED_DATES || origin.figure == ReleaseFigure.CORRECTED_CHANCE)) message("origin.unknown.product") else null
                line("unknown", listOfNotNull(message(if (origin.notKnown == NotKnown.FEW_RELEASES) "origin.unknown.few_releases" else learned.said("origin.unknown.${origin.notKnown.name.lowercase()}"), "$FEW_RELEASES"), unproved))
            }
        }
        added?.let {
            h3 { +message("origin.figure.additions") }
            dl("origin") { for ((name, sentences) in additionsOrigin(it, waiting = learned.project in replayed!!.waits)) line(name, sentences) }
        }
        if (learned.project != null) p { a(href = TRAINING_PAGE) { +message("training.heading") } }
    }
}
