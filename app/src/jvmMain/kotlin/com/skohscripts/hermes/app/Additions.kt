package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.forecast.FORECAST_SEED
import com.skohscripts.hermes.core.forecast.FlowItem
import com.skohscripts.hermes.core.forecast.Risk
import com.skohscripts.hermes.core.learning.ADDITIONS
import com.skohscripts.hermes.core.learning.Additions
import com.skohscripts.hermes.core.learning.CLOSING
import com.skohscripts.hermes.core.learning.NOT_BEFORE
import com.skohscripts.hermes.core.learning.NotBeforeTrial
import com.skohscripts.hermes.core.learning.CriterionTrial
import com.skohscripts.hermes.core.learning.FEWEST_CASES
import com.skohscripts.hermes.core.learning.FEWEST_JUDGED
import com.skohscripts.hermes.core.learning.FEW_RELEASES
import com.skohscripts.hermes.core.learning.LEAST_HELD
import com.skohscripts.hermes.core.learning.LEAST_RIGHT
import com.skohscripts.hermes.core.learning.LEAVING
import com.skohscripts.hermes.core.learning.OTHERS_WEIGHT
import com.skohscripts.hermes.core.learning.RecordedEvent
import com.skohscripts.hermes.core.learning.SUGGESTIONS
import com.skohscripts.hermes.core.learning.Settled
import com.skohscripts.hermes.core.learning.Shown
import com.skohscripts.hermes.core.learning.StayTrial
import com.skohscripts.hermes.core.learning.SuggestionTrials
import com.skohscripts.hermes.core.learning.TEXTS
import com.skohscripts.hermes.core.learning.TextTrial
import com.skohscripts.hermes.core.learning.TextTrials
import com.skohscripts.hermes.core.learning.Trial
import com.skohscripts.hermes.core.learning.Verdict
import com.skohscripts.hermes.core.learning.gained
import com.skohscripts.hermes.core.learning.riskOf
import com.skohscripts.hermes.core.learning.settled
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.storage.Prediction
import com.skohscripts.hermes.storage.TrainingRun
import kotlinx.datetime.LocalDate
import kotlinx.html.FlowContent
import kotlinx.html.h2
import kotlinx.html.id
import kotlinx.html.p
import kotlinx.html.span
import kotlinx.serialization.builtins.ListSerializer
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
    settled(said.mapNotNull { one -> one.outcome?.let { Shown(one.subject, LocalDate.parse(one.day), it.toInt() in Json.decodeFromString(Additions.serializer(), one.said)) } })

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

internal fun publicText(trial: Trial, key: String = "additions.public") =
    message(key, minOf(trial.cases, FEWEST_CASES), FEWEST_CASES, minOf(trial.releases, FEWEST_JUDGED), FEWEST_JUDGED)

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
        if (riskOf(dashboard.row, dashboard.corrected) == Risk.AT_RISK && added.range.p50 > 0) +" ${message("additions.risk")}"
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

/** What a training measured (machine-learning R61, R62), as "Training" says it: the [name] of what is learned, the [verdict], `null` with too little history or where the words alone serve, and its figures. */
private class TrainingSaid(val name: String, val verdict: Verdict?, val text: String)

private fun nameOf(use: String): String = message(when (use) { ADDITIONS -> "training.additions"; SUGGESTIONS -> "suggest.name.all"; else -> "${USES.getValue(use)}.name" })

/** What the [report] of a training of a [use] says, one for each criterion of the suggestions; nothing for one of a restored base that this version cannot read. */
private fun measured(use: String, report: String): List<TrainingSaid> = runCatching {
    if (use == SUGGESTIONS) return@runCatching Json.decodeFromString(SuggestionTrials.serializer(), report).criteria.map {
        TrainingSaid(message("suggest.name", it.name), it.verdict, listOfNotNull(suggestionsWorth(it), suggestionsAnswered(it)).joinToString(" "))
    }
    // "shown", not "better here": it is compared with nothing.
    if (use == NOT_BEFORE) return@runCatching Json.decodeFromString(ListSerializer(NotBeforeTrial.serializer()), report).map {
        TrainingSaid(nameOf(use), if (it.holds) Verdict.PUBLIC else Verdict.REFUSED, wordWorth(it))
    }
    if (use == TEXTS) return@runCatching Json.decodeFromString(TextTrials.serializer(), report).criteria.map { TrainingSaid(message("training.texts.of", it.trained.name), Verdict.PROVEN.takeIf { _ -> it.wins }, textsWorth(it)) }
    if (use == ADDITIONS) {
        val trial = Json.decodeFromString(Trial.serializer(), report)
        return@runCatching listOf(TrainingSaid(
            nameOf(use), trial.verdict,
            if (trial.verdict == Verdict.PUBLIC) publicText(trial, "training.public")
            else trial.scores!!.let { message("training.measured", trial.releases, trial.cases, gap(it.closer), gap(it.closer(it.high)), gap(it.closer(it.low)), trial.held) + if (trial.inside < LEAST_HELD) " " + message("training.measured.held", trial.inside, LEAST_HELD) else "" },
        ))
    }
    val trial = Json.decodeFromString(StayTrial.serializer(), report)
    listOf(TrainingSaid(
        nameOf(use), trial.verdict,
        if (trial.verdict == Verdict.PUBLIC) publicDays(USES.getValue(use), trial).replaceFirstChar { it.lowercase() }
        else listOfNotNull(
            trial.scores!!.let { message("training.remaining", trial.items, trial.cases, gap(it.closer), gap(it.closer(it.high)), gap(it.closer(it.low))) },
            trial.second?.let { if (it < LEAST_HELD) message("training.remaining.under", it, LEAST_HELD) else message("training.remaining.held", it) },
        ).joinToString(" "),
    ))
}.getOrDefault(emptyList())

/** The uses that "Training" lists, each with the start of the keys of its messages, in its order (machine-learning § The training page). */
internal val USES = linkedMapOf(ADDITIONS to "additions", LEAVING to "remaining.leaves", CLOSING to "remaining.closes", NOT_BEFORE to "notBefore", SUGGESTIONS to "suggest", TEXTS to "training.texts")

/** How many good suggestions a trial gave for 100 work items without a value. */
private fun goodOf100(trial: CriterionTrial): String = (100.0 * trial.right / trial.cases).let { decimal(it, if (it < 10) 1 else 0) }

/** What the training of the texts was worth for a criterion, beside the words alone (machine-learning R11, R60): it serves, or why it does not. */
private fun textsWorth(trial: TextTrial): String = when {
    trial.wins -> message("training.texts.better", goodOf100(trial.trained), goodOf100(trial.words), trial.trained.right, trial.trained.suggested, trial.trained.cases)
    trial.trained.level == null -> message("training.texts.unsure", LEAST_RIGHT)
    else -> message("training.texts.same", goodOf100(trial.trained), goodOf100(trial.words), trial.trained.cases)
}

/** What the last training of the texts read (machine-learning R69), and what each one of these [runs] was worth, the last first (R62). */
private fun FlowContent.textsRead(of: Reached, runs: List<TrainingRun>) {
    val trials = runs.mapNotNull { run -> run.report?.let { runCatching { run.at.take(10) to Json.decodeFromString(TextTrials.serializer(), it) }.getOrNull() } }
    val read = trials.firstOrNull()?.second?.read ?: return
    p(SECONDARY) { +message("training.texts.read", read.items, read.described, read.commented, read.links, read.subjects) }
    if (trials.size > 1) fold("texts", message("training.texts.runs"), message("training.texts.runs.holds", trials.size), tracker = of.name) {
        fun column(key: String) = message("training.texts.column.$key")
        dataTable(
            listOf<Column<Pair<String, TextTrial>>>(
                Column(column("criterion"), Kind.MAIN) { (_, one) -> +one.trained.name },
                Column(column("day"), Kind.DATE, 2) { (day) -> span(MONO) { +day } },
                Column(column("with"), Kind.NUMBER) { (_, one) -> +goodOf100(one.trained) },
                Column(column("without"), Kind.NUMBER) { (_, one) -> +goodOf100(one.words) },
            ),
            trials.flatMap { (day, all) -> all.criteria.map { day to it } },
            message("training.texts.runs.caption"),
        )
    }
}

/** Why a [use] of the tracker [of] has no measure yet (machine-learning § Errors and edge cases). */
internal fun waits(of: Reached, use: String): String = when {
    use == ADDITIONS && Part.RELEASES !in of.profile.deliveryTracker.parts -> message("training.apart.additions")
    of.tracker.pages != null && use == LEAVING -> message("training.paged.leaves")
    of.tracker.pages != null && (use == SUGGESTIONS || use == TEXTS) -> message("training.paged.suggestions")
    (use == SUGGESTIONS || use == TEXTS) && of.profile.categorisation?.criteria.isNullOrEmpty() -> message("suggest.criteria")
    use == SUGGESTIONS && Capability.HISTORY in of.tracker.capabilities && of.record?.let { it.project in it.past?.waits.orEmpty() } == true -> message("training.history")
    use == TEXTS -> message("training.texts.waits", FEWEST_CASES)
    use == LEAVING && of.profile.dependencies?.workflowStates.isNullOrEmpty() -> message("training.states")
    use == LEAVING && of.record?.let { it.project in it.past?.waits.orEmpty() } == true -> message(if (Capability.HISTORY in of.tracker.capabilities) "training.history" else "training.nobody")
    else -> message("training.waits")
}

/** What the trainings measured on the past of the project of each tracker, by use, the last first (machine-learning R61, R62): the learned figure beside the current one, with its verdict. */
internal fun FlowContent.measuredHere(trainings: List<Pair<Reached, Map<String, List<TrainingRun>>>>) {
    h2 {
        id = "measured"
        +message("training.measured.heading")
    }
    val said = trainings.map { (_, byUse) -> byUse.mapValues { (use, runs) -> runs.ended()?.report?.let { measured(use, it) }.orEmpty() } }
    // One tracker has its lines on the page; those of several are folded, but where a training failed.
    trainings.forEachIndexed { index, (of, byUse) ->
        if (trainings.size == 1) return@forEachIndexed measures(of, byUse, said[index]) { of.said(it) }
        val verdicts = said[index].values.flatten().mapNotNull { it.verdict }.groupingBy { it }.eachCount().toSortedMap()
        val holds = message("training.measures.holds", verdicts.values.sum()) + verdicts.map { (verdict, count) -> " · ${message("training.verdict.${verdict.name.lowercase()}")}${colon()}$count" }.joinToString("")
        fold("measured", message("training.measures"), holds, open = byUse.values.any { runs -> runs.any { it.failure != null } }, tracker = of.name) { measures(of, byUse, said[index]) { it } }
    }
    worthElsewhere(said.flatMap { it[SUGGESTIONS].orEmpty() }.map { it.verdict })
}

private fun List<TrainingRun>.ended() = firstOrNull { it.failure == null }

/** What the trainings of one tracker [found], by use, each line as [said] writes it: with the name of the tracker, unless its panel gives it. */
private fun FlowContent.measures(of: Reached, byUse: Map<String, List<TrainingRun>>, found: Map<String, List<TrainingSaid>>, said: (String) -> String) {
    for ((use, runs) in byUse) {
        val ended = runs.ended()
        val measured = found.getValue(use)
        for (one in measured.ifEmpty { listOf(TrainingSaid(nameOf(use), null, waits(of, use))) }) p {
            one.verdict?.let {
                chip(message("training.verdict.${it.name.lowercase()}"), when (it) { Verdict.PROVEN -> "done"; Verdict.PUBLIC -> null; Verdict.REFUSED -> "watch" })
                +" "
            }
            +said("${one.name}${colon()}${one.text}")
        }
        if (ended != null && measured.isNotEmpty()) p(SECONDARY) { +message("training.measured.day", ended.at.take(10), message("training.cause.${ended.cause}"), "${ended.seed}") }
        if (use == TEXTS) textsRead(of, runs)
        runs.firstOrNull { it.failure != null }?.let { failed ->
            p {
                chip(message("learning.failed"), "error")
                +" ${said(message("training.failed", failed.at.take(10), failed.failure!!))}"
            }
        }
    }
}
