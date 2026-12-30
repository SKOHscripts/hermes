package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemChange
import com.skohscripts.hermes.core.categorisation.Criterion
import com.skohscripts.hermes.core.categorisation.TriageQuery
import com.skohscripts.hermes.core.categorisation.scopedLabelChange
import com.skohscripts.hermes.core.learning.CriterionTrial
import com.skohscripts.hermes.core.learning.FEWEST_CASES
import com.skohscripts.hermes.core.learning.LEAST_BORNE
import com.skohscripts.hermes.core.learning.LEAST_RIGHT
import com.skohscripts.hermes.core.learning.LATEST_CATEGORISED
import com.skohscripts.hermes.core.learning.LearnedCriterion
import com.skohscripts.hermes.core.learning.Made
import com.skohscripts.hermes.core.learning.SUGGESTIONS
import com.skohscripts.hermes.core.learning.Suggestion
import com.skohscripts.hermes.core.learning.Verdict
import com.skohscripts.hermes.core.writes
import com.skohscripts.hermes.storage.LocalStore
import com.skohscripts.hermes.storage.Prediction
import io.ktor.http.HttpStatusCode
import io.ktor.http.formUrlEncode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.html.respondHtml
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.floor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.FlowOrPhrasingContent
import kotlinx.html.FormMethod
import kotlinx.html.InputType
import kotlinx.html.a
import kotlinx.html.br
import kotlinx.html.button
import kotlinx.html.dl
import kotlinx.html.form
import kotlinx.html.input
import kotlinx.html.p
import kotlinx.html.span
import kotlinx.serialization.json.Json

/** The page of the suggested values, one line for each value (machine-learning § The suggested values). */
internal const val SUGGESTIONS_PAGE = "/categorisation/suggestions"

/** The work items shown under a value, at most: the others come once these are answered. */
private const val SHOWN = 50

/** What became of a suggestion, as the base keeps it (machine-learning R47). */
private const val APPLIED = "applied"
internal const val REFUSED = "refused"

/** What names in the base a value suggested for a work item. */
private fun subject(number: Long, label: String) = "$number $label"

/** This record of a suggestion that a page made, as the training reads it (machine-learning R47). */
internal fun Prediction.made() = Made(subject.substringBefore(' ').toLong(), Json.decodeFromString(Suggestion.serializer(), said), day, outcome?.let { it == APPLIED })

/** Those of the suggestions that the pages [said] and nobody had answered, with the answer that the training [learned]: their work item has a value since (machine-learning R47). */
internal fun answered(said: List<Prediction>, learned: List<LearnedCriterion>): List<Prediction> {
    val known = learned.flatMap { it.made }.filter { it.applied != null }.associate { (subject(it.number, it.suggestion.value) to it.day) to it.applied!! }
    return said.filter { it.outcome == null }.mapNotNull { one -> known[one.subject to one.day]?.let { one.copy(outcome = if (it) APPLIED else REFUSED) } }
}

/** The work items of a project from which the suggestions learn again after another day or a tenth more of them, not at each refresh (machine-learning R18): some 10 s of work below, a minute above. */
private const val MANY = 1_000

/** What the last training of the suggestions gave a project of so many [items] (machine-learning R29): [from] names what it read, on its [day]; [said] is what the pages made of them until now. */
internal class LearnedValues private constructor(val from: Int, val day: String, private val items: Int, val criteria: List<LearnedCriterion>, private val made: MutableSet<String>) {
    constructor(from: Int, day: String, items: Int, criteria: List<LearnedCriterion>, said: List<Prediction>) :
        this(from, day, items, criteria.without(said.filter { it.outcome == REFUSED }.map { it.subject }.toSet()), said.mapTo(ConcurrentHashMap.newKeySet()) { it.subject })

    /** The same, once those of these [subjects] were refused. */
    fun without(subjects: Set<String>) = LearnedValues(from, day, items, criteria.without(subjects), made)

    /** Whether they still serve [today], with so many [items] in the project now, whatever changed (machine-learning R18). */
    fun serve(today: String, items: Int): Boolean = items > MANY && day == today && items * 10 < this.items * 11

    /** Those of the suggestions [shown], by subject, that no page had made yet: each is recorded once (machine-learning R19). */
    fun fresh(shown: Map<String, Suggestion>): Map<String, Suggestion> = shown.filterKeys(made::add)

    private companion object {
        fun List<LearnedCriterion>.without(subjects: Set<String>) =
            map { one -> LearnedCriterion(one.trial, one.suggested.filterNot { (number, it) -> subject(number, it.value) in subjects }, one.made) }
    }
}

/** A value that HERMES suggests for the [item] of a tracker of the page, which has none for this [criterion] (machine-learning R29). */
internal class Offer(val of: Triage, val item: WorkItem, val criterion: Criterion, val trial: CriterionTrial, val suggestion: Suggestion) {
    val subject get() = subject(item.number, suggestion.value)

    /** What names it in a form, beside those of the other trackers. */
    val value get() = "${of.of.value(item.number)} ${suggestion.value}"

    /** What names its value in the address that ticks every work item of it. */
    val line get() = listOfNotNull(of.of.name, suggestion.value).joinToString(" ")
}

/** What HERMES learned to suggest for a tracker, for who may write its work items: a suggestion is made to be applied or refused. */
internal fun ApplicationCall.learnedFor(of: Reached): LearnedValues? = if (writes && of.tracker.writes) of.record?.suggested else null

/** What was [learned] for the rows of a tracker that lack a value, the surest first; a value is one of the labels of that tracker (product R40). */
internal fun Triage.offers(learned: LearnedValues?): List<Offer> = criteria.withIndex().flatMap { (rank, criterion) ->
    val by = learned?.criteria?.find { it.trial.criterion == criterion.prefix } ?: return@flatMap emptyList()
    rows.mapNotNull { row -> by.suggested[row.item.number]?.takeIf { row.values[rank].isEmpty() && it.value in view.choices[rank] }?.let { Offer(this, row.item, criterion, by.trial, it) } }
}.sortedByDescending { it.suggestion.share }

/** Every value that HERMES suggests on [day] for the open work items of the trackers, by the [criteria] of each. */
private fun ApplicationCall.offers(criteria: Map<Reached, List<Criterion>>, store: LocalStore, day: String): Map<Reached, List<Offer>> =
    criteria.mapNotNull { (of, own) -> learnedFor(of)?.let { of to triage(of, own, store.workItemsOf(of), TriageQuery(), day).offers(it) } }.toMap()

/** Records those of these suggestions of this tracker that no page had made yet (machine-learning R19). */
internal fun Reached.showed(offers: List<Offer>) {
    val fresh = record?.suggested?.fresh(offers.associate { it.subject to it.suggestion }) ?: return
    record.showed(SUGGESTIONS, fresh.mapValues { Json.encodeToString(Suggestion.serializer(), it.value) })
}

/** The page of the suggested values and the answers to them (machine-learning R29, R47), for the trackers that have [criteria]; [back] reads the address of the page "Categorise" to return to. */
internal fun Route.suggestedValues(criteria: Map<Reached, List<Criterion>>, store: LocalStore, notice: Notice, err: (String) -> Unit, today: () -> String, back: (String) -> String) {
    get(SUGGESTIONS_PAGE) {
        val shown = notice.take()
        val offers = withContext(Dispatchers.IO) { call.offers(criteria, store, today()) }
        // One line for each value of each tracker, the surest first.
        val lines = offers.values.flatMap { all -> all.groupBy { it.criterion to it.suggestion.value }.values }.sortedByDescending { line -> line.sumOf { it.suggestion.share } / line.size }
        val ticked = lines.find { it.first().line == call.request.queryParameters["tick"] }
        for ((of, _) in offers) of.showed(lines.filter { it.first().of.of === of }.flatMap { it.take(SHOWN) })
        call.respondHtml {
            pageHead(message("suggest.pageTitle"))
            page("/categorisation", call.viewer) {
                pageTitle(message("suggest.heading"), null)
                lastNotice(shown)
                p { a(href = "/categorisation") { +message("suggest.back") } }
                if (offers.isEmpty()) return@page empty(message("suggest.off"))
                if (lines.isEmpty()) empty(message("suggest.none")) else p { +message("suggest.how") }
                lines.forEachIndexed { index, line -> valueLine(line, index, open = line === (ticked ?: lines.first()), ticked = line === ticked) }
                suggestionsOrigins(offers.keys)
            }
        }
    }
    post(SUGGESTIONS_PAGE) {
        if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
        val form = call.receiveParameters()
        // The button of a row names its suggestion; those of a line speak of what is ticked.
        val ofRow = form["refuse"]
        val asked = (if (ofRow != null) listOf(ofRow) else form.getAll("suggestion").orEmpty()).toSet()
        val to = if (ofRow != null) back(form["back"].orEmpty()) else SUGGESTIONS_PAGE
        // What is no longer suggested, or was filled meanwhile, is left as it is.
        val answered = withContext(Dispatchers.IO) { call.offers(criteria, store, today()) }.mapValues { (_, all) -> all.filter { it.value in asked } }.filterValues { it.isNotEmpty() }
        if (answered.isEmpty()) {
            notice.set(message(if (asked.isEmpty()) "suggest.nothing" else "suggest.gone"))
            return@post call.seeOther(to)
        }
        if (ofRow != null || form["answer"] == REFUSED) {
            for ((of, ones) in answered) of.record!!.refused(ones.associate { it.subject to it.suggestion })
            notice.set(message("suggest.refused", answered.values.sumOf { it.size }))
            return@post call.seeOther(to)
        }
        val plans = answered.map { (of, ones) ->
            val prefixes = criteria.getValue(of).filter { it.exclusive }.map { it.prefix }
            BulkPlan(of, ones.groupBy { it.item }.map { (item, its) ->
                val change = scopedLabelChange(item.labels, its.map { it.suggestion.value }, prefixes, of.profile.dependencies?.themes)
                item to WorkItemChange(addLabels = change.add, removeLabels = change.remove)
            })
        }
        call.seeOther(plans.send(Operation(message("suggest.heading"), SUGGESTIONS_PAGE), store, notice, err))
    }
}

/** The share of a suggestion, never cut in two lines. */
private fun percent(share: Double) = message("readiness.percent", "${floor(share * 100).toInt()}").replace(' ', '\u00A0')

/** The share of a suggestion and the work items that weighed the most for it, which bear its value (machine-learning R14). */
private fun FlowOrPhrasingContent.because(one: Offer) {
    +"${message("suggest.share", percent(one.suggestion.share))} "
    one.suggestion.because.forEachIndexed { index, number ->
        if (index > 0) +", "
        linked("${one.of.of.ref(number)}", one.of.byNumber[number]?.webUrl)
    }
}

/** The value that HERMES suggests in the cell of a row that has none, with its two answers (machine-learning R29, R47), sent with the form [formId] of the row. */
internal fun FlowContent.suggested(one: Offer, formId: String) = span("offered") {
    val label = one.suggestion.value
    val ref = "${one.of.of.ref(one.item.number)}"
    span(SUB) {
        chip(message("additions.learned"))
        +" "
        labelChip(label, one.of.dots?.prefix, one.of.dots?.ofLabel(label))
        +" "
        because(one)
        +". ${if (one.trial.verdict == Verdict.PUBLIC) message("suggest.row.public") else message("suggest.row.right", one.trial.right, one.trial.suggested)}"
    }
    span("actions") {
        button(type = ButtonType.submit, name = "suggested") {
            attributes["form"] = formId
            attributes["aria-label"] = message("suggest.apply.label", label, ref)
            value = label
            +message("suggest.apply")
        }
        +" "
        button(type = ButtonType.submit, name = "refuse") {
            attributes["form"] = formId
            attributes["aria-label"] = message("suggest.refuse.label", label, ref)
            formAction = SUGGESTIONS_PAGE
            value = one.value
            +message("suggest.refuse")
        }
    }
}

/** A value and the work items that HERMES suggests it for, each with its box, [ticked] once the person asked for all of them, and the answers for those that are ticked. */
private fun FlowContent.valueLine(line: List<Offer>, index: Int, open: Boolean, ticked: Boolean) {
    val first = line.first()
    val title = "${first.criterion.name}${colon()}${first.criterion.value(first.suggestion.value)}"
    val shown = line.take(SHOWN)
    val id = "value-${index + 1}"
    val tick = message("insight.do.tick", shown.size)
    fold(id, title, message("suggest.holds", line.size, percent(first.suggestion.share), percent(line.last().suggestion.share)), open, first.of.of.name) {
        form(action = SUGGESTIONS_PAGE, method = FormMethod.post) {
            val columns = listOf(
                Column<Offer>(message("suggest.column.keep"), Kind.CHECK) { one ->
                    input(type = InputType.checkBox, name = "suggestion") {
                        value = one.value
                        checked = ticked
                        attributes["aria-label"] = message("bulk.select", "${one.of.of.ref(one.item.number)}")
                    }
                },
                Column(message("categorise.column.item"), Kind.MAIN) { one ->
                    span(MONO) { linked("${one.of.of.ref(one.item.number)}", one.item.webUrl) }
                    +" ${one.item.title}"
                },
                Column(message("suggest.column.why"), Kind.TEXT, 2) { because(it) },
            )
            p {
                // An address, and not a script (R29): the page comes back with these boxes ticked.
                a(href = "$SUGGESTIONS_PAGE?${listOf("tick" to first.line).formUrlEncode()}#${listOfNotNull(id, first.of.of.name).joinToString("-")}", classes = LINK_BUTTON) {
                    attributes["aria-label"] = "$tick, $title"
                    +tick
                }
            }
            dataTable(columns, shown, name = title)
            if (line.size > SHOWN) note { +message("suggest.more", SHOWN, line.size) }
            p("stay") {
                button(type = ButtonType.submit, name = "answer", classes = MAIN_BUTTON) {
                    value = APPLIED
                    +message("suggest.apply.all")
                }
                +" "
                button(type = ButtonType.submit, name = "answer") {
                    value = REFUSED
                    +message("suggest.refuse.all")
                }
            }
        }
    }
}

/** How often the suggestions of a criterion were right (machine-learning R11, R29), or why it has none. */
internal fun suggestionsWorth(trial: CriterionTrial): String = when (trial.verdict) {
    null -> message("suggest.few", trial.categorised, trial.least)
    Verdict.PUBLIC -> message("suggest.public", trial.cases, FEWEST_CASES)
    Verdict.PROVEN -> message("suggest.right", trial.right, trial.suggested, trial.frequent, trial.cases)
    Verdict.REFUSED -> if (trial.level == null) message("suggest.hidden.level", LEAST_RIGHT) else message("suggest.hidden.frequent", trial.right, trial.suggested, trial.frequent, trial.cases)
}

/** What became of the values suggested for a criterion, counted apart from how often they were right (machine-learning R47); `null` before the first one. */
internal fun suggestionsAnswered(trial: CriterionTrial): String? =
    if (trial.proposed == 0) null else message("suggest.answered", trial.proposed, trial.applied, trial.refused, trial.proposed - trial.applied - trial.refused)

/** What the suggested values were worth on the public projects, once for all the criteria of a page, whose [verdicts] these are: it is the same for each (machine-learning R11). */
internal fun FlowContent.worthElsewhere(verdicts: List<Verdict?>) {
    if (Verdict.PUBLIC in verdicts) note { +message("suggest.public.worth") }
}

/** Under the suggestions of the [trackers]: what found them and what it is worth, with a link to "Training" (machine-learning R63), then the panel "Where this comes from" (R66), for each. */
internal fun FlowContent.suggestionsOrigins(trackers: Collection<Reached>) {
    for (of in trackers) suggestionsOrigin(of)
    worthElsewhere(trackers.flatMap { it.record?.suggested?.criteria.orEmpty() }.map { it.trial.verdict })
}

private fun FlowContent.suggestionsOrigin(of: Reached) {
    val learned = of.record?.suggested?.takeIf { it.criteria.isNotEmpty() } ?: return
    val shown = learned.criteria.filter { it.trial.verdict == Verdict.PROVEN || it.trial.verdict == Verdict.PUBLIC }
    fun each(ones: List<LearnedCriterion>, said: (CriterionTrial) -> String?) = ones.mapNotNull { one -> said(one.trial)?.let { "${one.trial.name}${colon()}$it" } }
    note {
        +of.said(message("suggest.found"))
        for (one in shown.map { it.trial }) {
            br()
            +"${if (one.trained) message("suggest.found.texts", one.name) else one.name}${colon()}${suggestionsWorth(one)}"
        }
        +" "
        a(href = "$TRAINING_PAGE#measured") { +message("training.heading") }
    }
    fold("origin", message("origin.heading"), message("origin.holds"), tracker = of.name) {
        dl("origin") {
            line("method", listOfNotNull(message("suggest.method", LEAST_RIGHT), message("suggest.method.texts").takeIf { shown.any { one -> one.trial.trained } }, message("suggest.trained", learned.day)))
            line("data", listOf(message("suggest.data", LATEST_CATEGORISED)) + each(learned.criteria) { trial -> message("suggest.data.one", trial.categorised) + trial.level?.takeIf { trial.verdict != Verdict.REFUSED }?.let { " " + message("suggest.data.level", percent(it)) }.orEmpty() })
            line("right", each(learned.criteria) { listOfNotNull(suggestionsWorth(it), suggestionsAnswered(it)).joinToString(" ") })
            line("unknown", listOf(message("suggest.unknown", LEAST_BORNE)))
        }
    }
}
