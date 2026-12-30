package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.backlog.BacklogFilter
import com.skohscripts.hermes.core.product.Subject
import com.skohscripts.hermes.core.product.SubjectLabel
import com.skohscripts.hermes.core.product.SubjectSource
import com.skohscripts.hermes.core.product.afterRename
import com.skohscripts.hermes.core.product.compared
import com.skohscripts.hermes.core.product.numberOf
import com.skohscripts.hermes.core.product.onCommonScale
import com.skohscripts.hermes.core.product.placeOf
import com.skohscripts.hermes.core.product.subjectsOf
import com.skohscripts.hermes.core.queues.PlanItem
import com.skohscripts.hermes.core.queues.PlanSource
import com.skohscripts.hermes.core.queues.QueueRules
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.core.themes.subjectReport
import com.skohscripts.hermes.core.themes.themeRow
import com.skohscripts.hermes.core.writes
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.HttpStatusCode
import io.ktor.http.encodeURLPathPart
import io.ktor.server.html.respondHtml
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.FormMethod
import kotlinx.html.a
import kotlinx.html.button
import kotlinx.html.form
import kotlinx.html.h2
import kotlinx.html.hiddenInput
import kotlinx.html.label
import kotlinx.html.li
import kotlinx.html.optGroup
import kotlinx.html.option
import kotlinx.html.p
import kotlinx.html.select
import kotlinx.html.span
import kotlinx.html.ul

/** The address of the page of the subject [name] (product R64), which any way to write it leads to. */
internal fun subjectAddress(name: String) = "/product/subjects/${compared(name).encodeURLPathPart()}"

/** What a person said of the labels of the tracker [of] (product R65). */
internal fun LocalStore.subjectLabels(of: Reached): Map<String, String> = of.profile.deliveryTracker.let { subjectLabels(it.apiUrl, it.project) }

/** What the subjects of the product read of the tracker [of] (product R27). */
internal fun LocalStore.subjectSource(of: Reached) = SubjectSource(workItemsOf(of), of.profile.dependencies?.themes, subjectLabels(of))

/** Keeps what a person said of the labels of the trackers [covered] once those of [of] are [renamed], from the old one to the new (product R65). */
internal fun LocalStore.followRenamed(covered: List<Reached>, of: Reached, renamed: Map<String, String>) {
    val changes = afterRename(covered.map(::subjectSource), covered.indexOf(of), renamed)
    transaction { for ((place, said) in changes) covered[place].profile.deliveryTracker.let { saveSubjectLabels(it.apiUrl, it.project, said) } }
}

/** The work items of the trackers [shown] in one plan (product R64): with several, on the common scale, where an identifier says the tracker of a work item. */
internal class OnePlan(private val shown: List<Themes>) {
    val items: List<PlanItem> = onCommonScale(shown.map { PlanSource(it.plan, QueueRules(), it.rules.separator, name = it.of.name, ranks = it.of.profile.priorityRanks) }).flatMap { it.items }

    private fun rules(item: PlanItem) = shown[placeOf(item.id)].rules

    /** The numbers of the work items of the [subject] in each tracker. */
    private fun numbers(subject: Subject) = shown.mapIndexed { place, one -> one.bearing(subject.labels.filter { it.place == place }.map { it.label }) }

    /** The row of the [subject] in "Themes", with those of the trackers that have one of its labels. */
    fun line(subject: Subject): ThemeLine {
        val numbers = numbers(subject)
        val parts = subject.labels.map { it.place }.distinct().map { place -> shown[place].let { one -> one to themeRow(subject.name, one.plan.filter { it.id in numbers[place] }) { one.rules } } }
        return ThemeLine(themeRow(subject.name, items.filter { numberOf(it.id) in numbers[placeOf(it.id)] }, ::rules), parts, subject)
    }

    /** The report of the [subject], with the part of each tracker; a line has the priority that its tracker gives. */
    fun report(subject: Subject): Reported {
        val numbers = numbers(subject)
        val own = shown.map { one -> one.plan.associateBy { it.id } }
        return Reported(
            subject.name, message("subject.empty", subject.name), subjectReport(items, subject.name, ::rules) { numberOf(it.id) in numbers[placeOf(it.id)] },
            items.map { it.copy(priority = own[placeOf(it.id)].getValue(numberOf(it.id)).priority) },
            shown.mapIndexed { place, one -> one to subjectReport(one.plan, subject.name, { one.rules }) { it.id in numbers[place] } },
        )
    }
}

/** The subject [name] of the [sources] (product R64), whatever has it: none when no label does. */
private fun subjectOf(sources: List<SubjectSource>, name: String): Subject = subjectsOf(sources).firstOrNull { it.key == compared(name) } ?: Subject(name, emptyList(), emptyList())

/**
 * The page of a subject of the product (product R64), over the trackers [covered] by the pages of the themes among all the [trackers], and the
 * form that says which labels are in it (product R65), which writes in [store] only. With one tracker, neither is there.
 */
internal fun Route.subjectPage(covered: List<Reached>, trackers: List<Reached>, store: LocalStore, notice: Notice, insights: Insights?) {
    get("/product/subjects/{name}") {
        val asked = call.parameters["name"].orEmpty()
        if (covered.size < 2 || compared(asked).isEmpty()) return@get call.respond(HttpStatusCode.NotFound)
        val sources = withContext(Dispatchers.IO) { covered.map(store::subjectSource) }
        val whole = subjectOf(sources, asked)
        // The trackers of the subject, and those that the filter keeps of them.
        val places = whole.labels.map { it.place }.distinct()
        val names = places.mapNotNull { covered[it].name }
        val kept = call.keptTrackers(names)
        val links = withContext(Dispatchers.IO) { store.linksOf(trackers) }
        val shown = places.filter { covered[it].keptBy(kept) }.map { Themes(covered[it], sources[it], links[covered[it]]) }
        // The labels at the places of the trackers shown.
        val subject = whole.copy(labels = whole.labels.mapNotNull { label -> shown.indexOfFirst { it.of === covered[label.place] }.takeIf { it >= 0 }?.let { label.copy(place = it) } })
        val reported = OnePlan(shown).report(subject)
        val numbers = (reported.report.openItems + reported.report.closedItems).map { reported.of(it).of.name to numberOf(it) }.toSet()
        val block = insights.block(call, store) { insight -> insight.ofWorkItems && insight.items.any { (it.ref.tracker to it.ref.number) in numbers } || insight.isOfTheme(asked, shown.map { it.of.name }) }
        val lines = withContext(Dispatchers.IO) { shown.map { it.of }.ifEmpty { covered }.map { it to store.refreshTime(it.profile.deliveryTracker) } }
        val said = notice.take()
        val writes = call.viewer.let { it == null || Permission.WORK_ITEMS_WRITE in it.permissions }
        val closest = if (!writes) emptyMap() else {
            val own = whole.labels.map { it.place to it.label }.toSet()
            val items = sources.flatMapIndexed { place, source -> source.items.filter { item -> item.labels.any { place to it in own } }.map { covered[place].ref(it.number) to it } }
            sources.withIndex().associate { (place, source) ->
                val labelled = source.items.flatMap { item -> item.labels.distinct().map { it to item } }.groupBy({ it.first }, { it.second }).filterKeys { place to it !in own }
                place to insights?.same?.closestLabels(items, covered[place], labelled).orEmpty()
            }
        }
        call.respondHtml {
            pageHead(message("theme.pageTitle", subject.name))
            page("/themes", call.viewer, WIDE) {
                pageTitle(
                    message("subject.heading", subject.name), line = { projectLines(lines, { it.first }) { refreshed(it.second) } },
                    actions = { a(href = "/themes", classes = LINK_BUTTON) { +message("theme.back") } },
                )
                lastNotice(said)
                trackerForm(subjectAddress(subject.name), names, kept)
                block?.invoke(this)
                report(reported) {
                    labels(subject, shown, keeping(kept, subjectAddress(subject.name)), writes)
                    out(whole, covered, sources, keeping(kept, subjectAddress(subject.name)), writes)
                    if (writes) add(whole, covered, sources, closest, keeping(kept, subjectAddress(subject.name)))
                }
            }
        }
    }
    post("/product/subjects/{name}") {
        if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
        val asked = call.parameters["name"].orEmpty()
        val form = call.receiveParameters()
        val (tracker, label) = form["label"].orEmpty().split(' ', limit = 2).let { it.first() to it.getOrElse(1) { "" } }
        val place = covered.indexOfFirst { it.name == tracker }
        if (covered.size < 2 || compared(asked).isEmpty() || place < 0) return@post call.respond(HttpStatusCode.NotFound)
        val belongs = form["in"] == "yes"
        withContext(Dispatchers.IO) {
            val sources = covered.map(store::subjectSource)
            val source = sources[place]
            val name = subjectOf(sources, asked).name
            val shown = "$tracker $label"
            if (label !in source.said && source.items.none { label in it.labels }) return@withContext notice.set(message("subject.unknown", shown), true)
            // Said again, it changes nothing: the subject that the label is in meanwhile stays.
            if (source.isIn(label, name) != belongs) covered[place].profile.deliveryTracker.let { store.saveSubjectLabels(it.apiUrl, it.project, mapOf(label to source.saying(label, name, belongs))) }
            notice.set(message(if (belongs) "subject.added" else "subject.removed", shown, name), false)
        }
        call.seeOther(keeping(call.keptTrackers(covered.mapNotNull { it.name }), subjectAddress(asked)))
    }
}

/** The form that says whether a label of the tracker [of] is in the subject of the page at [path] (product R65). */
private fun FlowContent.say(path: String, of: Reached, label: String, belongs: Boolean, text: String) = form(action = path, method = FormMethod.post) {
    hiddenInput(name = "label") { value = "${of.name} $label" }
    hiddenInput(name = "in") { value = if (belongs) "yes" else "no" }
    button(type = ButtonType.submit) {
        attributes["aria-label"] = "$text: ${of.name} $label"
        +text
    }
}

/** The labels of the [subject] in the trackers [shown] (product R64), which a person takes out of it when they may [write]. */
private fun FlowContent.labels(subject: Subject, shown: List<Themes>, path: String, write: Boolean) {
    if (subject.labels.isEmpty()) return
    val rows = subject.labels.map { label ->
        val one = shown[label.place]
        val row = themeRow(label.label, one.plan.filter { it.id in one.bearing(listOf(label.label)) }) { one.rules }
        ThemeLine(row, listOf(one to row), label = label)
    }
    fun ThemeLine.theme() = label!!.label.takeIf { of.source.nameOf(it) != null }?.substring(of.prefix.length)
    h2 { +message("subject.labels") }
    val main = Column<ThemeLine>(message("subject.column.label"), Kind.MAIN) { line ->
        val (_, label, byHand, borne) = line.label!!
        val theme = line.theme()
        val address = if (theme != null) reportAddress(theme, line.of.of.name) else address(BacklogFilter(label = label, trackers = listOfNotNull(line.of.of.name)))
        span(theme?.let { line.of.dots?.of(it) } ?: KIND) { a(href = address) { span(MONO) { +label } } }
        if (byHand) under { +message("subject.byHand") }
        if (!borne) under { +message("subject.unborne") }
    }
    val edit = Column<ThemeLine>(message("themes.column.edit"), Kind.ACTIONS) { line ->
        menu({ +message("themes.column.edit") }, label = message("themes.edit", line.of.of.named(line.label!!.label)), atEnd = true) {
            say(path, line.of.of, line.label.label, false, message("subject.takeOut"))
            line.theme()?.takeIf { line.of.of.tracker.writes }?.let { themeForms(line.of, it, emptyList()) }
        }
    }
    dataTable(themeColumns(shown, main, edit.takeIf { write }, several = true), rows, name = message("subject.labels"), id = "labels")
    // The rows count a work item of two labels twice, the subject once.
    val twice = shown.withIndex().sumOf { (place, one) -> subject.labels.filter { it.place == place }.map { it.label }.let { own -> one.items.values.count { item -> !item.notDelivered && item.labels.distinct().count { it in own } > 1 } } }
    if (twice > 0) note { +message("subject.twice", twice) }
}

/** The themes that have the name of the [subject] and are not in it (product R64): a person puts them back when they may [write]. */
private fun FlowContent.out(subject: Subject, covered: List<Reached>, sources: List<SubjectSource>, path: String, write: Boolean) {
    if (subject.out.isEmpty()) return
    h2 { +message("subject.out") }
    ul {
        for ((place, label) in subject.out) li {
            span(MONO) { +"${covered[place].name} $label" }
            sources[place].subjectOf(label)?.let { other ->
                +" · "
                a(href = subjectAddress(other)) { +message("subject.heading", other) }
            }
            if (write) say(path, covered[place], label, true, message("subject.putBack"))
        }
    }
}

/** The choice of a label to add to the [subject] (product R65): the [closest] of each tracker by the texts of their work items (R28), then all those that they bear, its themes first. */
private fun FlowContent.add(subject: Subject, covered: List<Reached>, sources: List<SubjectSource>, closest: Map<Int, List<String>>, path: String) = fold("add-label", message("subject.add"), message("subject.add.holds")) {
    val own = subject.labels.map { it.place to it.label }.toSet()
    form(action = path, method = FormMethod.post) {
        hiddenInput(name = "in") { value = "yes" }
        p {
            label {
                +"${message("subject.column.label")} "
                select {
                    name = "label"
                    required = true
                    option {
                        value = ""
                        +message("subject.add.choose")
                    }
                    fun choices(place: Int, name: String, labels: List<String>) {
                        if (labels.isNotEmpty()) optGroup(name) {
                            for (label in labels) option {
                                value = "${covered[place].name} $label"
                                +label
                            }
                        }
                    }
                    for ((place, labels) in closest) choices(place, message("subject.add.closest", covered[place].name.orEmpty()), labels)
                    sources.forEachIndexed { place, source ->
                        choices(place, covered[place].name.orEmpty(), source.items.flatMapTo(sortedSetOf()) { it.labels }.filter { place to it !in own }.partition { source.nameOf(it) != null }.toList().flatten())
                    }
                }
            }
            +" "
            button(type = ButtonType.submit) { +message("subject.add.save") }
        }
        note { +message("subject.add.note") }
    }
}
