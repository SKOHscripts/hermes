package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.learning.ADDITIONS
import com.skohscripts.hermes.core.learning.BaseProject
import com.skohscripts.hermes.core.learning.Brings
import com.skohscripts.hermes.core.learning.Contribution
import com.skohscripts.hermes.core.learning.CorrectedDates
import com.skohscripts.hermes.core.learning.MEASURED_PROJECTS
import com.skohscripts.hermes.core.learning.MEASURED_RELEASES
import com.skohscripts.hermes.core.learning.Measure
import com.skohscripts.hermes.core.learning.Reach
import com.skohscripts.hermes.core.learning.Reading
import com.skohscripts.hermes.core.learning.Selection
import com.skohscripts.hermes.core.learning.selection
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.storage.LocalStore
import com.skohscripts.hermes.storage.TrainingRun
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.server.application.Application
import io.ktor.server.html.respondHtml
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import java.nio.file.Path
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.FlowOrPhrasingContent
import kotlinx.html.FormMethod
import kotlinx.html.HTML
import kotlinx.html.InputType
import kotlinx.html.TBODY
import kotlinx.html.ThScope
import kotlinx.html.a
import kotlinx.html.button
import kotlinx.html.fieldSet
import kotlinx.html.form
import kotlinx.html.h1
import kotlinx.html.h2
import kotlinx.html.hiddenInput
import kotlinx.html.id
import kotlinx.html.input
import kotlinx.html.label
import kotlinx.html.legend
import kotlinx.html.p
import kotlinx.html.role
import kotlinx.html.span
import kotlinx.html.tbody
import kotlinx.html.td
import kotlinx.html.th
import kotlinx.html.thead
import kotlinx.html.tr
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** The address of the page of what the models learn from (machine-learning R61, R67). */
internal const val TRAINING_PAGE = "/learning/training"

/** How long the answer waits for a measure or a training: most have ended by then, and the page never loads itself again (machine-learning § Decisions and pitfalls). */
internal const val WAITS_MILLIS = 3_000L

/** The open releases whose dates the page gives, for each project (machine-learning § The training page). */
private const val RELEASES_SHOWN = 5

/** A project that the page lists (machine-learning R67): what the base holds of it, whose releases may be kept [apart] (product R37), or one that is only named in the [Selection]. */
private class Listed(val id: String, val project: BaseProject?, val delivered: Int, val own: Boolean, val new: Boolean, val waits: Boolean, val apart: Boolean = false) {
    val host get() = id.substringBefore('/')
    val path get() = id.substringAfter('/')
}

/** An open release with its corrected dates, [now] and [before] the last change of the selection. */
private class Moved(val release: String, val now: CorrectedDates, val before: CorrectedDates?)

/**
 * What the page knows of a project of the profile, which learns: [of] it, its [project] in the base, its open releases, the last measure, how many releases it
 * delivered, what its dates rest on, the day since when it learns [alone], `null` when it does not (product R39), and, with learning on, its trainings by use.
 */
private class Learner(val of: Reached, val project: BaseProject, val moved: List<Moved>, val measure: Measure?, val delivered: Int, val rests: String, val alone: String?, val trainings: Map<String, List<TrainingRun>>) {
    val record get() = of.record!!

    /** Whether its releases are among its uses (product R37): the dates of another have nothing to learn, nor to teach. */
    val dated get() = Part.RELEASES in of.profile.deliveryTracker.parts
}

/** What one reading of the base gives the page: the reach in place, whoever learns alone, and what the others [brought] to each tracker of a product (product R39). */
private class Training(private val reach: Reading, val brought: Map<BaseProject, Contribution>, val learners: List<Learner>, val listed: List<Listed>) {
    val selection get() = reach.selection

    /** Whether there is something to choose: another project that can teach, or a choice made before (machine-learning R67). */
    val chooses = learners.count { it.dated } > 1 || selection != Selection() || listed.any { !it.own && it.delivered > 0 }

    /** What `listed` brings to each project that learns, by the last measure. */
    fun brings(listed: Listed): List<Pair<Learner, Contribution>> = learners.mapNotNull { one -> one.measure?.found?.find { it.project == listed.id }?.let { one to it } }

    /** The projects of the base whose past the reach gives to [one]. */
    fun teach(one: Learner) = listed.filter { it.project != null && it.project != one.project && it.delivered > 0 && reach.teaches(it.project, one.project) }

    /** Whether the [measure] of [one] was made with other projects than those that teach it now (machine-learning R68). */
    fun stale(one: Learner, measure: Measure) =
        measure.selection != selection || measure.found.size < MEASURED_PROJECTS && teach(one).any { taught -> measure.found.none { it.project == taught.id } }

    /** The projects that harm and still teach (machine-learning R68). */
    val harms = learners.filter { it.alone == null }.flatMap { one ->
        one.measure?.found.orEmpty().filter { found -> found.brings == Brings.HARMS && teach(one).any { it.id == found.project } }.map { one to it }
    }
}

/** The profile [json] with the [selection], whose keys are left out when they say what HERMES does without them. */
private fun withSelection(json: JsonObject, selection: Selection): JsonObject {
    val learning = (json["learning"] as? JsonObject).orEmpty() - "unselected" - "datesReach" + listOfNotNull(
        ("unselected" to JsonArray(selection.unselected.sorted().map(::JsonPrimitive))).takeIf { selection.unselected.isNotEmpty() },
        ("datesReach" to JsonPrimitive(selection.dates.key)).takeIf { selection.dates != Selection().dates },
    )
    return JsonObject(if (learning.isEmpty() && "learning" !in json) json else json + ("learning" to JsonObject(learning)))
}

/**
 * The selection that the form [sent] describes, from the one [saved] (machine-learning R67). A project that the page did not show stays as it
 * was. The box of a tracker that was changed wins over those of its projects, as nothing ticks them without a script.
 */
private fun selectionOf(sent: Parameters, saved: Selection): Selection {
    fun all(name: String) = sent.getAll(name).orEmpty().toSet()
    val shown = all("shown")
    val changed = (all("tracker") - all("was")).associateWith { true } + (all("was") - all("tracker")).associateWith { false }
    val ticked = all("teaches")
    val teaches = shown.filter { changed[it.substringBefore('/')] ?: (it in ticked) }.toSet()
    return Selection(saved.unselected - shown + (shown - teaches), Reach.entries.find { it.key == sent["reach"] } ?: saved.dates)
}

/**
 * The page "Training" (machine-learning § The training page): what the models learn from (R67) and what each project brings to the
 * dates (R68), for the [trackers] that a record follows. The selection is saved in the profile [file]; a demo has none, and keeps it until it stops.
 */
internal fun Application.trainingPage(trackers: List<Reached>, store: LocalStore, file: Path?, notice: Notice, today: () -> String = { "${LocalDate.now()}" }) {
    val profile = trackers.first().profile

    /** The trackers whose project the base holds. */
    fun learning() = trackers.filter { it.record?.project != null }

    /** Why nothing is learned here, `null` when something is. */
    fun why(): String? = when {
        profile.learning?.record == false -> message("learning.record.off")
        trackers.all { it.record == null } -> message("learning.record.notOpen")
        learning().isEmpty() -> message("training.excluded")
        else -> null
    }

    suspend fun read(): Training? {
        val learning = learning()
        val record = learning.first().record!!
        val replayed = record.past?.takeIf { learning.all { one -> one.record!!.past != null } } ?: return null
        val selection = replayed.past.selection
        val former = record.former
        val (held, new) = record.projects()
        val delivered = replayed.past.releases.groupingBy { it.project }.eachCount()
        val learners = learning.map { of ->
            val project = of.record!!.project!!
            val releases = of.record.releases(store, today())
            val moved = if (project in replayed.apart) emptyList() else withContext(Dispatchers.Default) {
                releases.rows.asSequence().filter { it.remaining > 0 && it.milestone?.open != false }.mapNotNull { row ->
                    releases.corrected(row, replayed.past, project)?.let { now -> Moved(row.release, now, former?.let { releases.corrected(row, replayed.past, project, it) }) }
                }.take(RELEASES_SHOWN).toList()
            }
            val reading = replayed.past.reading
            val rests = if (project in replayed.apart) message("training.apart") else
                listOfNotNull(correctionText(reading.correction(replayed.past.releases, project, kotlinx.datetime.LocalDate.parse(today())), replayed.names), replayed.awaits(project)).joinToString(" ")
            val alone = if (project in reading.alone) of.record.aloneSince() else null
            Learner(of, project, moved, of.record.measured(), delivered[project] ?: 0, rests, alone, if (record.learns) USES.keys.associateWith { if (it == ADDITIONS && project in replayed.apart) emptyList() else of.record.trainings(it) } else emptyMap())
        }
        val known = held.map { one ->
            // The only project that learns has no box: it always reads its own past, and nobody else does.
            Listed(one.id, one, delivered[one] ?: 0, own = one == learners.singleOrNull { it.dated }?.project, new = one in new, waits = one in replayed.waits, apart = one in replayed.apart)
        }
        val gone = (selection.unselected - known.map { it.id }.toSet()).map { Listed(it, null, 0, own = false, new = false, waits = false) }
        return Training(replayed.past.reading.copy(alone = emptySet()), replayed.past.brought, learners, (known + gone).sortedWith(compareBy({ !it.own }, { -it.delivered }, { it.id })))
    }

    /** Saves in the profile what [change] makes of its selection, and has it serve at once; what the notice says. */
    suspend fun save(change: (Selection) -> Selection): Said = withContext(Dispatchers.IO) {
        val record = learning().first().record!!
        var next = change(record.selection)
        if (file != null) changeProfile(file) { json, product ->
            next = change(product.trackers.first().learning.selection())
            withSelection(json, next)
        }?.let { return@withContext it }
        val changed = next != record.selection
        record.select(next)
        record.selectionSaved()
        Said(message(if (changed) "training.saved" else "settings.unchanged"), false)
    }

    routing {
        get(TRAINING_PAGE) {
            val shown = notice.take()
            var why = why()
            val training = if (why != null) null else try {
                read()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                why = message("learning.base.failed", e.message.orEmpty())
                null
            }
            val viewer = call.viewer
            val learns = trackers.any { it.record?.learns == true }
            call.respondHtml { training(profile, viewer, why, training, shown, learns) }
        }
        post("$TRAINING_PAGE/selection") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            if (why() != null) return@post call.respond(HttpStatusCode.NotFound)
            val sent = call.receiveParameters()
            notice.set(save { selectionOf(sent, it) })
            call.seeOther(TRAINING_PAGE)
        }
        post("$TRAINING_PAGE/contributions") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            if (why() != null) return@post call.respond(HttpStatusCode.NotFound)
            val able = learning().map { it.record!! }.filter { record -> record.past?.past?.releases.orEmpty().count { it.project == record.project } >= MEASURED_RELEASES }
            val measures = able.map { it.measure() }
            withTimeoutOrNull(WAITS_MILLIS) { measures.joinAll() }
            call.seeOther("$TRAINING_PAGE#contributions")
        }
    }
}

private fun HTML.training(profile: Profile, viewer: Viewer?, why: String?, training: Training?, shown: Said?, learns: Boolean) {
    pageHead(message("training.pageTitle"))
    page("/learning", viewer) {
        h1 { +message("training.heading") }
        lastNotice(shown)
        if (why != null) {
            p { +why }
            return@page
        }
        p { +message(if (learns) "training.on" else "training.none") }
        val administers = viewer == null || Permission.ADMIN_SETTINGS in viewer.permissions
        learningSwitch(learns, administers, TRAINING_PAGE)
        if (training == null || training.listed.none { it.project != null }) {
            p { +message(if (training == null) "corrected.reading" else "learning.record.empty") }
            return@page
        }
        if (learns) measuredHere(training.learners.map { it.of to it.trainings })
        h2 {
            id = "selection"
            +message("training.selection.heading")
        }
        for (one in training.learners) {
            p { +one.of.said(one.rests) }
            // A profile of one tracker compares nothing by itself (product R39).
            if (one.dated && training.learners.size > 1 && training.teach(one).isNotEmpty()) decided(one, training.brought[one.project])
        }
        for ((one, found) in training.harms) p {
            chip(message("training.brings.harms"), "watch")
            +" ${one.of.said(message("training.harms", found.project, -found.scores!!.closer))}"
        }
        if (!training.chooses) {
            p {
                +if (training.listed.any { it.apart }) message("training.alone.apart") else message("training.alone", training.listed.count { !it.own })
                settingLink(profile, "learning.sources", viewer)
            }
        } else if (administers) {
            form(action = "$TRAINING_PAGE/selection", method = FormMethod.post) {
                projects(training, boxes = true)
                reach(training)
                p("stay") { button(type = ButtonType.submit, classes = MAIN_BUTTON) { +message("training.save") } }
            }
        } else {
            projects(training, boxes = false)
            p { +"${message("training.reach")}${colon()}${message("training.reach.${training.selection.dates.key}")}" }
        }
        moved(training)
        contributions(training, administers)
    }
}

/** What was decided for a tracker of the product, and why (product R39): it learns alone, or from the others, whom the comparison [brought] says to help or not. */
private fun FlowContent.decided(one: Learner, brought: Contribution?) = p {
    val scores = brought?.scores
    if (one.alone != null) chip(message("training.past.alone.chip"), "watch")
    val said = when {
        scores == null -> message("training.past.few", brought?.releases ?: 0, MEASURED_RELEASES)
        else -> {
            val range = message("training.interval", gap(scores.closer(scores.high)), gap(scores.closer(scores.low)))
            if (one.alone != null) message("training.past.alone", one.alone, -scores.closer, range, brought.releases) else message("training.past.kept", gap(scores.closer), range, brought.releases)
        }
    }
    +"${if (one.alone != null) " " else ""}${one.of.said(said)}"
}

/** The projects by tracker, each with what it can teach and what it brings (machine-learning R67, R68), and its box when the reader may change it. */
private fun FlowContent.projects(training: Training, boxes: Boolean) = cardTable(message("training.projects.caption")) {
    val measured = training.learners.any { it.measure != null }
    thead {
        tr {
            th(ThScope.col) { +message("learning.column.project") }
            th(ThScope.col) { +message("training.column.delivered") }
            if (measured) th(ThScope.col) { +message("training.column.brings") }
        }
    }
    tbody {
        for ((host, projects) in training.listed.groupBy { it.host }) {
            tr {
                th(ThScope.row) {
                    colSpan = if (measured) "3" else "2"
                    trackerBox(host, projects.filterNot { it.own || it.apart }.map { it.id !in training.selection.unselected }, boxes)
                }
            }
            for (one in projects) project(training, one, boxes, measured)
        }
    }
}

/** The name of a tracker, with a box for its projects when it has two or more to tick (machine-learning R67). */
private fun FlowOrPhrasingContent.trackerBox(host: String, ticked: List<Boolean>, boxes: Boolean) {
    if (!boxes || ticked.size < 2) {
        +host
        return
    }
    val all = ticked.all { it }
    if (all) hiddenInput(name = "was") { value = host }
    label {
        input(type = InputType.checkBox, name = "tracker") {
            value = host
            checked = all
        }
        +" $host "
        span(SECONDARY) { +message("training.tracker.all") }
    }
}

private fun TBODY.project(training: Training, one: Listed, boxes: Boolean, measured: Boolean) = tr {
    val teaches = one.id !in training.selection.unselected
    td {
        if (boxes && !one.own && !one.apart) {
            hiddenInput(name = "shown") { value = one.id }
            label {
                input(type = InputType.checkBox, name = "teaches") {
                    value = one.id
                    checked = teaches
                }
                +" ${one.path}"
            }
        } else {
            +one.path
        }
        if (one.new) {
            +" "
            chip(message("training.new"), "watch")
        }
        val notes = listOfNotNull(
            "training.own".takeIf { one.own }, "training.unselected".takeIf { !teaches && !one.apart }, "training.apart.row".takeIf { one.apart }, "training.gone".takeIf { one.project == null }, "learning.waits".takeIf { one.waits },
        )
        if (notes.isNotEmpty()) under { +notes.joinToString(" · ") { message(it) } }
    }
    td { span(MONO) { +if (one.project == null || one.apart) NO_VALUE else "${one.delivered}" } }
    if (measured) td {
        val brings = training.brings(one)
        if (brings.isEmpty()) +NO_VALUE
        brings.forEachIndexed { index, (learner, found) ->
            if (index > 0) +" "
            word(found.brings, learner.of)
        }
    }
}

/** A word on what a project brings (machine-learning R68), after the name of the tracker [of] the project that learns when the product has several. */
private fun FlowContent.word(brings: Brings, of: Reached) =
    chip(of.said(message("training.brings.${brings.name.lowercase()}")), if (brings == Brings.HELPS) "done" else if (brings == Brings.HARMS) "watch" else null)

/** How far the dates look for the past of the other projects (machine-learning R67). */
private fun FlowContent.reach(training: Training) = fieldSet {
    legend { +message("training.reach") }
    val trackers = training.listed.mapNotNull { it.project?.tracker }.distinct().size
    for (one in Reach.entries) {
        val offered = when (one) {
            Reach.PRODUCT -> training.learners.size > 1
            Reach.TRACKER -> trackers > 1
            Reach.PROJECT, Reach.SELECTED -> true
        }
        if (!offered && training.selection.dates != one) continue
        label {
            input(type = InputType.radio, name = "reach") {
                value = one.key
                checked = training.selection.dates == one
            }
            +" ${message("training.reach.${one.key}")}"
        }
        +" "
    }
}

/** The corrected dates of the open releases, with those that the selection before gave (machine-learning R67). */
private fun FlowContent.moved(training: Training) {
    h2 {
        id = "dates"
        +message("training.dates.heading")
    }
    val moved = training.learners.flatMap { one -> one.moved.map { one to it } }
    if (moved.isEmpty()) return empty(message("training.dates.none"))
    val before = moved.any { (_, it) -> it.before != null }
    if (before) p { +message(if (moved.any { (_, it) -> it.before?.p50 != it.now.p50 || it.before?.p85 != it.now.p85 }) "training.dates.moved" else "training.dates.same") }
    cardTable(message("training.dates.caption")) {
        thead { tr { for (column in listOf("training.column.release", "corrected.figure.half", "corrected.figure.cautious")) th(ThScope.col) { +message(column) } } }
        tbody {
            for ((one, it) in moved) tr {
                th(ThScope.row) { +one.of.named(it.release) }
                for ((now, was) in listOf(it.now.p50 to it.before?.p50, it.now.p85 to it.before?.p85)) td {
                    span(MONO) { +correctedDate(now) }
                    if (it.before != null && was != now) under { +message("training.dates.was", correctedDate(was)) }
                }
            }
        }
    }
}

/** What each project brings to the dates (machine-learning R68): the button, or why there is none, and the figures of the last measure. */
private fun FlowContent.contributions(training: Training, administers: Boolean) {
    // Nothing to compare: the page of a lone project stays short.
    if (!training.chooses) return
    h2 {
        id = "contributions"
        +message("training.contributions.heading")
    }
    p { +message("training.contributions.what", MEASURED_PROJECTS) }
    val able = training.learners.filter { training.teach(it).isNotEmpty() }
    val ready = able.filter { it.delivered >= MEASURED_RELEASES }
    for (one in able - ready.toSet()) p { +one.of.said(message("training.contributions.few", one.delivered, MEASURED_RELEASES)) }
    if (able.isEmpty()) p { +message("training.contributions.nobody") }
    for (one in training.learners) {
        one.record.measureFailure?.let { failure ->
            p {
                chip(message("learning.failed"), "error")
                +" ${one.of.said(message("training.contributions.failed", failure))}"
            }
        }
        one.measure?.let { p { +one.of.said(message(if (training.stale(one, it)) "training.contributions.stale" else "training.contributions.day", it.day)) } }
    }
    if (training.learners.any { it.record.measuring }) {
        p {
            role = "status"
            +"${message("training.contributions.running")} "
            a(href = "$TRAINING_PAGE#contributions") { +message("training.contributions.see") }
        }
    } else if (administers && ready.isNotEmpty()) {
        form(action = "$TRAINING_PAGE/contributions", method = FormMethod.post) { p { button(type = ButtonType.submit) { +message("training.contributions.button") } } }
    }
    for (one in training.learners) one.measure?.takeIf { it.found.isNotEmpty() }?.let { figures(one.of, it.found) }
}

/** The figures of a measure, in a folded panel (machine-learning R68). */
private fun FlowContent.figures(of: Reached, found: List<Contribution>) = fold("contribution-figures", message("training.figures.heading"), message("training.figures.holds"), tracker = of.name) {
    p { +message("training.figures.what") }
    cardTable(message("training.figures.caption")) {
        thead { tr { for (column in listOf("learning.column.project", "training.column.compared", "training.column.gap", "training.column.scores")) th(ThScope.col) { +message(column) } } }
        tbody {
            for (one in found) tr {
                th(ThScope.row) { +one.project }
                td { span(MONO) { +"${one.releases}" } }
                val scores = one.scores
                if (scores == null) {
                    td { +message("training.brings.too_few") }
                    td { +NO_VALUE }
                } else {
                    td {
                        +gap(scores.closer)
                        under { +message("training.interval", gap(scores.closer(scores.high)), gap(scores.closer(scores.low))) }
                    }
                    td { span(MONO) { +message("training.scores", score(scores.with), score(scores.without)) } }
                }
            }
        }
    }
}

internal fun score(value: Double) = decimal(value, 2)

/** By how much the dates are [closer], in words (machine-learning § What a project brings). */
internal fun gap(closer: Int) = if (closer < 0) message("training.further", -closer) else message("training.closer", closer)
