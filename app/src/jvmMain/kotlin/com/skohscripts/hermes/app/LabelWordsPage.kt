package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.product.Product
import com.skohscripts.hermes.core.product.contextOf
import com.skohscripts.hermes.core.product.conventionsOf
import com.skohscripts.hermes.core.product.parseProduct
import com.skohscripts.hermes.core.product.trackerBoxes
import com.skohscripts.hermes.core.product.trackersIn
import com.skohscripts.hermes.core.product.withConventions
import com.skohscripts.hermes.core.profile.BLOCKED
import com.skohscripts.hermes.core.profile.DeliveryTrackerSettings
import com.skohscripts.hermes.core.profile.LabelRow
import com.skohscripts.hermes.core.profile.LabelWords
import com.skohscripts.hermes.core.profile.NO_MEANING
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.ProfileException
import com.skohscripts.hermes.core.profile.STATE_MEANINGS
import com.skohscripts.hermes.core.profile.WordGroup
import com.skohscripts.hermes.core.profile.clashes
import com.skohscripts.hermes.core.profile.labelWords
import com.skohscripts.hermes.core.profile.priority
import com.skohscripts.hermes.core.profile.saveLabels
import com.skohscripts.hermes.core.profile.usualRank
import com.skohscripts.hermes.core.profile.usualState
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.parseQueryString
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.html.respondHtml
import io.ktor.server.request.receiveText
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.FormMethod
import kotlinx.html.HTML
import kotlinx.html.InputType
import kotlinx.html.ThScope
import kotlinx.html.a
import kotlinx.html.button
import kotlinx.html.details
import kotlinx.html.div
import kotlinx.html.fieldSet
import kotlinx.html.form
import kotlinx.html.hiddenInput
import kotlinx.html.h1
import kotlinx.html.id
import kotlinx.html.input
import kotlinx.html.label
import kotlinx.html.legend
import kotlinx.html.li
import kotlinx.html.p
import kotlinx.html.role
import kotlinx.html.span
import kotlinx.html.strong
import kotlinx.html.summary
import kotlinx.html.table
import kotlinx.html.tbody
import kotlinx.html.td
import kotlinx.html.th
import kotlinx.html.thead
import kotlinx.html.title
import kotlinx.html.tr
import kotlinx.html.ul
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.nio.file.Files
import java.nio.file.Path

/** The address of the page that says what the labels mean (label-words R1). */
internal const val LABELS_PAGE = "/settings/labels"

/** Far above the two fields a row of the 1000 work items that HERMES reads of a project can ask for. */
private const val FIELDS = 100_000

/** What the page says of the meaning [id]: "Next to start", "Priority 2". */
private fun meaningName(id: String) = when {
    id.startsWith("priority.") -> message("labels.meaning.priority", id.substringAfter('.'))
    id in STATE_MEANINGS || id == NO_MEANING -> message("labels.meaning.$id")
    else -> id
}

/** The page of the labels of this tracker (label-words R1), which its address names when the product has several. */
internal val Reached.labelsPage: String get() = LABELS_PAGE + name?.let { "?tracker=$it" }.orEmpty()

/**
 * What one reading of the [file] and of the cache gives the page: the [profile] of the tracker, and the [conventions] of the file that it
 * reads, those of its place in the list, [index], or the file itself when it lists none.
 */
private class Read(val file: JsonObject, private val index: Int?, val profile: Profile, val words: LabelWords, val refreshedAt: String?) {
    val conventions: JsonObject get() = conventionsOf(file, index)

    /** The file once this tracker reads [next] (label-words R8). */
    fun saved(next: JsonObject): JsonObject = if (index == null) next else withConventions(file, index, next)
}

private fun conventionsOf(file: JsonObject, index: Int?) = if (index == null) file else conventionsOf(file, index)

/** The page of the tracker [of], one of [all], or why it has no form (label-words R12): [words] is `null` then. */
private fun HTML.labelsPage(viewer: Viewer?, of: Reached, all: List<Reached>, read: Read?, why: String?, shown: Said?, restart: Boolean, sent: Parameters?, clashes: List<Pair<String, List<String>>>) {
    pageHead(message("labels.pageTitle"))
    page("/settings", viewer, WIDE, top = true, saysRestart = true) {
        pageTitle(message("labels.heading"), line = read?.let { { projectLine(of); +" · ${message("labels.open", it.words.open)}"; refreshed(it.refreshedAt) } })
        // One page for each tracker, whose labels are its own (R12).
        if (of.name != null) p {
            +"${message("filter.tracker")}${colon()}"
            all.forEachIndexed { index, one ->
                if (index > 0) +" · "
                if (one === of) strong { +one.name.orEmpty() } else a(href = one.labelsPage) { +one.name.orEmpty() }
            }
        }
        lastNotice(shown, viewer)
        for ((meaning, labels) in clashes) {
            p {
                role = "alert"
                chip(message("notice.failed"), "error")
                +" ${message("labels.clash.before")} "
                labels.forEachIndexed { index, label ->
                    if (index > 0) +" ${message("labels.and")} "
                    a(href = "#${rowId(read!!.words, label)}") { +"\"$label\"" }
                }
                +" ${message("labels.clash", meaningName(meaning))}"
            }
        }
        if (restart) restartForm(message("labels.restart"))
        if (read == null) {
            p {
                +why.orEmpty()
                if (why == message("labels.neverRead", message("refresh.button"))) {
                    +" "
                    a(href = of.workItems) { +message("nav.workItems") }
                }
            }
            return@page
        }
        p { +message("labels.intro") }
        form(action = LABELS_PAGE, method = FormMethod.post) {
            of.name?.let { hiddenInput(name = "tracker") { value = it } }
            choices(read.words, sent?.let(::byLabel).orEmpty(), sent?.get("themes"))
            p("stay") { button(type = ButtonType.submit, classes = MAIN_BUTTON) { +message("labels.save") } }
        }
    }
}

/**
 * The meaning sent for each label. A label is sent as a value, `label.<n>` beside `meaning.<n>`: Ktor does not read back a
 * space in the name of a field.
 */
private fun byLabel(fields: Parameters): Map<String, String> = fields.names().filter { it.startsWith("label.") }
    .mapNotNull { name -> fields["meaning.${name.removePrefix("label.")}"]?.let { fields[name].orEmpty() to it } }.toMap()

private fun rowId(words: LabelWords, label: String) = "label-${words.rows.indexOfFirst { it.label == label }}"

private fun FlowContent.choices(words: LabelWords, sent: Map<String, String>, theme: String?) {
    if (words.shared.isNotEmpty()) p { +message("labels.shared", words.shared.keys.sorted().joinToString { message("labels.group.${it.name.lowercase()}") }) }
    if (words.rows.none { it.count > 0 }) p { +message("labels.none") }
    val (first, others) = words.rows.partition { it.first }
    if (first.isNotEmpty()) rows(words, first, sent)
    if (others.isNotEmpty()) {
        details("fold") {
            // Open after a form was sent: what it was refused for may be inside.
            if (first.isEmpty() || sent.isNotEmpty()) attributes["open"] = "open"
            summary {
                +message("labels.others", others.size)
                span(SECONDARY) { +" ${others.take(5).joinToString(" · ") { "${it.label} ${it.count}" }}${if (others.size > 5) " · …" else ""}" }
            }
            rows(words, others, sent)
        }
    }
    if (words.rows.any { it.toChoose }) p { +message("labels.blocked") }
    themes(words, theme)
    unused(words)
}

private fun FlowContent.rows(words: LabelWords, rows: List<LabelRow>, sent: Map<String, String>) {
    val meanings = listOf(NO_MEANING) + STATE_MEANINGS + (1..words.levels).map(::priority)
    div("table-card label-words") {
        table {
            thead {
                tr {
                    th(scope = ThScope.col) { +message("labels.column.label") }
                    th(scope = ThScope.col) { +message("labels.column.open") }
                    for (meaning in meanings) th(scope = ThScope.col) { +meaningName(meaning) }
                }
            }
            tbody {
                for (row in rows) {
                    tr {
                        id = rowId(words, row.label)
                        th(scope = ThScope.row) {
                            hiddenInput(name = "label.${words.rows.indexOf(row)}") { value = row.label }
                            +row.label
                            row.proposed?.let { proposed ->
                                +" "
                                span(QUALIFIER) {
                                    title = message("labels.proposed.why", if (usualState(row.label) == proposed) meaningName(proposed) else meaningName(priority((usualRank(row.label) ?: 0).coerceAtLeast(1))))
                                    +message("labels.proposed")
                                }
                            }
                            if (row.toChoose) {
                                +" "
                                span(QUALIFIER) { +message("labels.toChoose") }
                            }
                        }
                        td("count") { +"${row.count}" }
                        val chosen = sent[row.label] ?: row.shown
                        val index = words.rows.indexOf(row)
                        for (meaning in meanings) {
                            td("meaning") {
                                label {
                                    input(type = InputType.radio, name = "meaning.$index") {
                                        value = meaning
                                        checked = chosen == meaning
                                        attributes["aria-label"] = "${row.label}, ${row.count}: ${meaningName(meaning)}"
                                    }
                                    span("name") { +meaningName(meaning) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun FlowContent.themes(words: LabelWords, sent: String?) {
    if (words.themes.isEmpty()) {
        p { +message("labels.themes.none") }
        return
    }
    val chosen = sent ?: words.theme
    fieldSet {
        legend { +message("labels.themes") }
        for (theme in words.themes) {
            label {
                input(type = InputType.radio, name = "themes") {
                    value = theme.prefix
                    checked = chosen == theme.prefix
                }
                val named = words.rows.filter { it.label.startsWith(theme.prefix) }.joinToString { it.label }
                +" ${theme.prefix} "
                span(SECONDARY) { +message("labels.themes.count", theme.labels, theme.items, named) }
            }
            +" "
        }
        label {
            input(type = InputType.radio, name = "themes") {
                value = ""
                checked = chosen.isEmpty()
            }
            +" ${message("labels.meaning.none")}"
        }
    }
}

/** The words of the example that "Save" takes out (label-words R9). */
private fun FlowContent.unused(words: LabelWords) {
    if (words.unused.isEmpty()) return
    p { +message("labels.unused") }
    ul {
        for (group in WordGroup.entries) {
            val held = words.unused[group] ?: continue
            li { +"${message("labels.group.${group.name.lowercase()}")}${colon()}${held.joinToString()}" }
        }
    }
    p { +message("labels.unused.criteria") }
}

/**
 * The page that says what the labels mean (label-words): the labels of the work items of one of the [trackers], which the
 * field `tracker` names when there are several, and whose profile is [file], `null` in a demo. It asks the tracker nothing. It offers to restart as "Settings" does when
 * HERMES [restarts] from its window, `product` being what runs.
 */
internal fun Application.labelWordsPage(
    trackers: List<Reached>, product: Product, file: Path?, store: LocalStore, notice: Notice, restarts: Boolean = false,
) {
    /** The tracker that the address or the form names, the first without a name; `null` for a name that the product does not have. */
    fun named(fields: Parameters): Reached? = fields["tracker"].let { name -> if (name == null) trackers.first() else trackers.find { it.name == name } }

    /** The file as JSON, or `null` when it cannot be read. */
    fun stored(): JsonObject? = file?.let { runCatching { Json.parseToJsonElement(Files.readString(it)) as? JsonObject }.getOrNull() }

    /** What the page of the tracker [of] is built from, or the sentence that takes its place (R12). */
    fun read(of: Reached): Pair<Read?, String?> {
        if (file == null) return null to message("settings.demo")
        val json = stored() ?: return null to message("settings.unreadable")
        val read = runCatching { parseProduct("$json") }.getOrNull() ?: return null to message("settings.unreadable")
        // By its address and its project: the file may give it a name that it does not run with yet, or another one.
        fun DeliveryTrackerSettings.place() = apiUrl to project
        val profile = if ("product" !in json) read.trackers.single() else read.read.find { it.deliveryTracker.place() == of.profile.deliveryTracker.place() } ?: return null to message("labels.notListed")
        val index = if ("product" in json) trackersIn(json).map { trackerBoxes(it).name }.indexOf(profile.deliveryTracker.name) else null
        val refreshed = store.refreshTime(of.profile.deliveryTracker) ?: return null to message("labels.neverRead", message("refresh.button"))
        val own = profile.copy(example = of.profile.example)
        val followed = if (own.deliveryTracker.followed) contextOf(trackersIn(json)[index!!]) else null
        return Read(json, index, own, labelWords(own, conventionsOf(json, index), store.workItemsOf(of), followed), refreshed) to null
    }

    suspend fun ApplicationCall.answer(of: Reached, status: HttpStatusCode, shown: Said?, sent: Parameters? = null, clashes: List<Pair<String, List<String>>> = emptyList()) {
        val (read, why) = withContext(Dispatchers.IO) { read(of) }
        // Not from another machine, and only while what the file says waits for a restart (settings R4).
        val late = restarts && !fromAnotherMachine(this) && withContext(Dispatchers.IO) { savedProduct(file, product) }?.let { it != product } == true
        respondHtml(status) { labelsPage(viewer, of, trackers, read, why, shown, late, sent, clashes) }
    }

    routing {
        get(LABELS_PAGE) {
            val of = named(call.request.queryParameters) ?: return@get call.respond(HttpStatusCode.NotFound)
            call.answer(of, HttpStatusCode.OK, notice.take())
        }
        post(LABELS_PAGE) {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            if (file == null) return@post call.respond(HttpStatusCode.NotFound)
            // Two fields a row: beyond the 1000 that Ktor reads by default, the last rows and the themes would be dropped.
            // A literal "+" is sent as "%2B": a bare one is a space.
            val fields = parseQueryString(call.receiveText().replace("+", "%20"), limit = FIELDS)
            val of = named(fields) ?: return@post call.respond(HttpStatusCode.NotFound)
            // The page says why there is nothing to save, a tracker that the file no longer lists among others.
            val read = withContext(Dispatchers.IO) { read(of) }.first ?: return@post call.seeOther(of.labelsPage)
            val words = read.words
            // A field or a value that the page does not offer is ignored.
            val offered = (listOf(NO_MEANING) + STATE_MEANINGS + (1..words.levels).map(::priority)).toSet()
            val sent = byLabel(fields)
            val choices = words.rows.mapNotNull { row -> sent[row.label]?.takeIf { it in offered }?.let { row.label to it } }.toMap()
            val clashes = words.clashes(choices)
            if (clashes.isNotEmpty()) return@post call.answer(of, HttpStatusCode.BadRequest, null, fields, clashes)
            val said = withContext(Dispatchers.IO) {
                val next = read.saved(saveLabels(read.profile, read.conventions, words, choices, fields["themes"]))
                if (next == read.file) return@withContext Said(message("settings.unchanged"), false)
                try {
                    val text = profileText(next)
                    parseProduct(text).served()
                    writeProfile(file, text)
                    Said(message(if (savedProduct(file, product) != product) "settings.saved" else "settings.saved.inUse"), false)
                } catch (e: ProfileException) {
                    Said("${message("settings.refused", e.problems.size)} ${e.problems.joinToString("; ")}", true)
                } catch (e: java.io.IOException) {
                    Said(message("settings.notWritten", "$file", e.message ?: e::class.java.simpleName), true)
                }
            }
            notice.set(said)
            call.seeOther(of.labelsPage)
        }
    }
}
