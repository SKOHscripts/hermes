package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.forecast.FORECAST_SEED
import com.skohscripts.hermes.core.forecast.FlowItem
import com.skohscripts.hermes.core.forecast.Risk
import com.skohscripts.hermes.core.learning.Additions
import com.skohscripts.hermes.core.learning.FEWEST_CASES
import com.skohscripts.hermes.core.learning.FEWEST_JUDGED
import com.skohscripts.hermes.core.learning.FEW_RELEASES
import com.skohscripts.hermes.core.learning.LEAST_HELD
import com.skohscripts.hermes.core.learning.OTHERS_WEIGHT
import com.skohscripts.hermes.core.learning.RecordedEvent
import com.skohscripts.hermes.core.learning.Settled
import com.skohscripts.hermes.core.learning.Shown
import com.skohscripts.hermes.core.learning.Trial
import com.skohscripts.hermes.core.learning.Verdict
import com.skohscripts.hermes.core.learning.gained
import com.skohscripts.hermes.core.learning.settled
import com.skohscripts.hermes.storage.Prediction
import com.skohscripts.hermes.storage.TrainingRun
import kotlinx.datetime.LocalDate
import kotlinx.html.FlowContent
import kotlinx.html.h2
import kotlinx.html.id
import kotlinx.html.p
import kotlinx.serialization.json.Json

/** The training that serves (machine-learning R11, R18): its [day], what its replay gave, and what the ranges once shown were worth, `null` while they are too few (R13). */
internal class Trained(val day: String, val trial: Trial, val settled: Settled?)

/** The work items that a release will probably gain (machine-learning R27): their [range], learned from so many delivered [releases] of its project, and the training that lets it show. */
internal class ToBeAdded(val range: Additions, val releases: Int, val by: Trained)

/** Those that the pages [said] of releases whose milestone is closed since, with what these really gained, counted as the replay counts it (machine-learning R19). */
internal fun outcomes(said: List<Prediction>, items: List<FlowItem>, events: List<RecordedEvent>, milestones: List<Milestone>, nearFinal: List<String>): List<Prediction> {
    val over = milestones.filterNot { it.open }.map { it.title }.toSet()
    val waiting = said.filter { it.outcome == null && it.subject in over }
    val gained = gained(items, events, waiting.groupBy({ it.subject }) { LocalDate.parse(it.day) }, nearFinal)
    return waiting.mapNotNull { one -> gained.getValue(one.subject)[LocalDate.parse(one.day)]?.let { one.copy(outcome = "$it") } }
}

/** What the ranges that the pages [said] were worth, once their releases were over (machine-learning R13). */
internal fun worthOf(said: List<Prediction>): Settled? =
    settled(said.mapNotNull { one -> one.outcome?.let { Shown(one.subject, LocalDate.parse(one.day), Json.decodeFromString(Additions.serializer(), one.said), it.toInt()) } })

/** The sentence on the work items still to come (machine-learning § The page of a release). */
internal fun additionsText(range: Additions): String = when {
    range.p90 == 0 -> message("additions.none")
    range.p10 == range.p90 -> message("additions.one", range.p50)
    else -> message("additions.range", range.p10, range.p90, range.p50)
}

/** How often such ranges held: here, or on the public projects while the project has too few cases (machine-learning R11, R12). */
private fun worthText(by: Trained): String = when {
    by.settled != null -> message("additions.settled", by.settled.held, by.settled.releases)
    by.trial.verdict == Verdict.PUBLIC -> publicText(by.trial)
    else -> message("additions.held", by.trial.held, by.trial.releases)
}

private fun publicText(trial: Trial) = message("additions.public", trial.cases, FEWEST_CASES, trial.releases, FEWEST_JUDGED)

private fun restsText(releases: Int) = if (releases == 0) message("additions.rests.public") else message("additions.rests", releases, OTHERS_WEIGHT)

/** Why the learned figure is not shown (machine-learning R11): its ranges first, then its gap to the current method. */
private fun refusedText(trial: Trial): String =
    if (trial.inside < LEAST_HELD) message("additions.refused.held", trial.inside, trial.cases, LEAST_HELD)
    else message("additions.refused", score(trial.scores!!.with), score(trial.scores!!.without), trial.cases)

/**
 * What the page of a release says of the work items still to come, under its answer (machine-learning R2, R27): the learned range,
 * marked so, what such ranges were worth and what they rest on; or why it is not shown.
 */
internal fun FlowContent.toBeAdded(dashboard: VersionDashboard) {
    val added = dashboard.added ?: return
    if (added.by.trial.verdict == Verdict.REFUSED) return p(SECONDARY) { +refusedText(added.by.trial) }
    p {
        chip(message("additions.learned"))
        +" ${additionsText(added.range)}"
        if (dashboard.row.risk == Risk.AT_RISK && added.range.p50 > 0) +" ${message("additions.risk")}"
    }
    p(SECONDARY) {
        if (added.by.settled?.reliable == false) {
            chip(message("additions.unreliable"), "watch")
            +" "
        }
        +"${worthText(added.by)} ${restsText(added.releases)}"
    }
}

/** The four lines of the panel "Where this comes from" on these work items (machine-learning R66). */
internal fun additionsOrigin(added: ToBeAdded, waiting: Boolean): List<Pair<String, List<String>>> {
    val trial = added.by.trial
    return listOf(
        "method" to listOf(message("additions.method", added.by.day, "$FORECAST_SEED"), message("additions.method.dates")),
        "data" to listOf(restsText(added.releases)),
        "right" to listOfNotNull(worthText(added.by), trial.scores?.takeIf { trial.verdict == Verdict.PROVEN }?.let { message("additions.closer", it.closer, trial.releases) }),
        "unknown" to listOf(
            when {
                added.releases == 0 -> message("additions.unknown.no_past")
                added.releases < FEW_RELEASES -> message("origin.unknown.few_releases", "$FEW_RELEASES")
                waiting -> message("origin.unknown.history_waits")
                else -> message("origin.unknown.changes")
            },
        ),
    )
}

/** What the trainings of the additions measured on the past of the project of each tracker [of], the last first (machine-learning R61, R62): the learned figure beside the current one, with its verdict. */
internal fun FlowContent.measuredHere(trainings: List<Pair<Reached, List<TrainingRun>>>) {
    h2 {
        id = "measured"
        +message("training.measured.heading")
    }
    for ((of, runs) in trainings) {
        val ended = runs.firstOrNull { it.failure == null }
        // A restored base may hold one that this version cannot read.
        val trial = ended?.report?.let { runCatching { Json.decodeFromString(Trial.serializer(), it) }.getOrNull() }
        p {
            if (trial != null) {
                chip(message("training.verdict.${trial.verdict.name.lowercase()}"), when (trial.verdict) { Verdict.PROVEN -> "done"; Verdict.PUBLIC -> null; Verdict.REFUSED -> "watch" })
                +" "
            }
            +of.said(
                "${message("training.additions")}${colon()}" + when (trial?.verdict) {
                    null -> message("training.waits")
                    Verdict.PUBLIC -> message("training.public", trial.cases, FEWEST_CASES, trial.releases, FEWEST_JUDGED)
                    else -> trial.scores!!.let { message("training.measured", trial.releases, trial.cases, gap(it.closer), gap(it.closer(it.high)), gap(it.closer(it.low)), trial.held) + if (trial.inside < LEAST_HELD) " " + message("training.measured.held", trial.inside, LEAST_HELD) else "" }
                },
            )
        }
        if (trial != null) p(SECONDARY) { +message("training.measured.day", ended.at.take(10), message("training.cause.${ended.cause}"), "${ended.seed}") }
        runs.firstOrNull { it.failure != null }?.let { failed ->
            p {
                chip(message("learning.failed"), "error")
                +" ${of.said(message("training.failed", failed.at.take(10), failed.failure!!))}"
            }
        }
    }
}
