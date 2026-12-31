package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.product.MAX_TRACKERS
import com.skohscripts.hermes.core.product.Product
import com.skohscripts.hermes.core.product.TRACKER_RULES
import com.skohscripts.hermes.core.product.adding
import com.skohscripts.hermes.core.product.contextOf
import com.skohscripts.hermes.core.product.delivers
import com.skohscripts.hermes.core.product.isExample
import com.skohscripts.hermes.core.product.isShared
import com.skohscripts.hermes.core.product.listing
import com.skohscripts.hermes.core.product.ownRules
import com.skohscripts.hermes.core.product.parseProduct
import com.skohscripts.hermes.core.product.proposedName
import com.skohscripts.hermes.core.product.trackerBoxes
import com.skohscripts.hermes.core.product.trackersIn
import com.skohscripts.hermes.core.product.with
import com.skohscripts.hermes.core.product.withTrackers
import com.skohscripts.hermes.core.product.withUses
import com.skohscripts.hermes.core.profile.DeliveryTrackerSettings
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.profile.ProfileRule
import com.skohscripts.hermes.core.profile.ValueType
import com.skohscripts.hermes.core.profile.at
import com.skohscripts.hermes.providers.MOST_WORK_ITEMS
import com.skohscripts.hermes.providers.ProjectAddress
import com.skohscripts.hermes.providers.REQUESTS_PER_GB
import com.skohscripts.hermes.providers.TokenRights
import com.skohscripts.hermes.providers.TrackerProbe
import com.skohscripts.hermes.providers.probe
import com.skohscripts.hermes.providers.projectAddress
import com.skohscripts.hermes.providers.projectAddresses
import io.ktor.client.HttpClient
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.html.respondHtml
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.FormMethod
import kotlinx.html.HTML
import kotlinx.html.InputType
import kotlinx.html.a
import kotlinx.html.button
import kotlinx.html.code
import kotlinx.html.details
import kotlinx.html.div
import kotlinx.html.fieldSet
import kotlinx.html.form
import kotlinx.html.h1
import kotlinx.html.h2
import kotlinx.html.h3
import kotlinx.html.hiddenInput
import kotlinx.html.id
import kotlinx.html.input
import kotlinx.html.label
import kotlinx.html.legend
import kotlinx.html.li
import kotlinx.html.option
import kotlinx.html.p
import kotlinx.html.passwordInput
import kotlinx.html.role
import kotlinx.html.section
import kotlinx.html.select
import kotlinx.html.small
import kotlinx.html.span
import kotlinx.html.summary
import kotlinx.html.textInput
import kotlinx.html.ul
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlin.math.ceil
import kotlin.math.roundToInt

/** The page that adds a tracker (settings R20). Not under that of the trackers, where a name may be any word. */
internal const val ADD_TRACKER = "/settings/add-tracker"

/** The page of the tracker [name] (settings R22). */
internal fun trackerPage(name: String) = "/settings/trackers/$name"

private const val TAKE_OUT = "take-out"
private const val REDMINE = "redmine"
private val PROVIDER_NAMES = mapOf("gitlab" to "GitLab", "github" to "GitHub", REDMINE to "Redmine")

/** The keys of a tracker that its page has under their own name, beside those of its context. */
private val OWN_KEYS = setOf("provider", "apiUrl", "project", "refreshAfterHours")
private val TRACKER_KEYS = TRACKER_RULES.associateBy { it.key }
private val ADDRESS_OF_AN_API = Regex(TRACKER_KEYS.getValue("apiUrl").pattern!!.regex)

/** The identifier, on the page of a tracker, of the field of the [key] of the profile that names it (settings R10). */
internal fun ownFieldOf(key: String): String = key.substringAfter('.').let { own -> "v:${if (own in OWN_KEYS) own else key}" }

/** What the pages of the trackers know of HERMES that runs (settings R19, R20): the [client] that reaches an address, when a tracker was last [read], how far its first [reading] is, and whether it [refused] its token. */
internal class TrackersHere(
    val client: (String) -> HttpClient = { Outbound.direct().client(it) },
    val read: (DeliveryTrackerSettings) -> String? = { null },
    val reading: (DeliveryTrackerSettings) -> String? = { null },
    val refused: (DeliveryTrackerSettings) -> Boolean = { false },
)

/** The trackers of the profile [file], listed whether it lists them or names them (settings R19); it throws for one that a start refuses. */
private class Trackers(val file: JsonObject) {
    val listed = listing(file)
    val all: List<JsonObject> = trackersIn(listed)

    /** The product of the file as it is, whose names say where each secret is. */
    val was: Product = parseProduct("$file")

    /** What tells this file from another one, or from itself once it changed (settings R25). */
    val print = "${UUID.nameUUIDFromBytes("$file".toByteArray())}"

    fun named(name: String?): JsonObject? = all.find { it.name == name }

    /** Where the secret of [tracker] is, by the name that the file gives it. */
    fun secretOf(tracker: JsonObject): Secret = if (!delivers(tracker)) requestKeyOf(was) else tokenOf(was, if ("product" in file) tracker.name else "")

    /** The file without the tracker [name], `null` for the only one that the product delivers. */
    fun without(name: String): JsonObject? = all.filterNot { it.name == name }.takeIf { left -> left.any(::delivers) }?.let { withTrackers(listed, it) }
}

private fun Saving.trackers(): Trackers? = stored()?.let { file -> runCatching { Trackers(file) }.getOrNull() }

private val JsonObject.name get() = own("name")
private fun JsonObject.own(key: String) = (this[key] as? JsonPrimitive)?.content.orEmpty()

/** Whether requests take part in the links, and no tracker of work items does (product R50). */
private val List<JsonObject>.unlinked get() = filter { Part.LINKS in trackerBoxes(it).ticked }.let { linked -> linked.isNotEmpty() && linked.none(::delivers) }
private val JsonObject.settings get() = DeliveryTrackerSettings(own("provider"), own("apiUrl"), own("project"))
private val JsonObject.writes get() = own("access") == "write"
private val DeliveryTrackerSettings.place get() = apiUrl.removeSuffix("/") to project

/** Where the secret of the tracker [name] of this product is. */
private fun Product.secretOf(name: String): Secret = if (requestTrackers.any { it.name == name }) requestKeyOf(this) else tokenOf(this, name)

/** What becomes of each secret when the trackers of [before] become those of [after], where the one that was [named] has another name (settings R24). */
private fun moves(before: Trackers, after: Product, named: (String) -> String = { it }): List<Pair<Secret, Secret>> =
    before.all.filter(::delivers).zip(before.was.trackers).mapNotNull { (listed, was) ->
        after.trackers.find { it.deliveryTracker.name == named(listed.name) }?.let { tokenOf(before.was, was.deliveryTracker.name) to tokenOf(after, it.deliveryTracker.name) }
    } + listOfNotNull((requestKeyOf(before.was) to requestKeyOf(after)).takeIf { before.was.requestTrackers.isNotEmpty() && after.requestTrackers.isNotEmpty() })

/** The sentences on the secrets that a variable gives and that HERMES will look for in another one (settings R24). */
private fun Saving.variables(moves: List<Pair<Secret, Secret>>): List<String> =
    moves.filter { (from, to) -> from.variable != to.variable && env[from.variable].asSecret() != null }.map { (from, to) -> message("trackers.variable", from.variable, to.variable) }

/** One tracker of the page "Settings" (settings R19). */
internal class TrackerCard(val tracker: String, val title: String, val where: String, val uses: String, val state: List<Pair<String, String?>>, val read: String?, val reading: String?, val example: Boolean)

/** The trackers of the file for the page "Settings" (settings R19), `null` when they cannot be read. It reads the file and the keyring. */
internal fun Saving.trackerCards(here: TrackersHere): List<TrackerCard>? = trackers()?.takeIf { keyring != null }?.let { trackers ->
    val running = product.read.map { it.deliveryTracker.place } + product.requestTrackers.map { it.apiUrl.removeSuffix("/") to "" }
    trackers.all.map { tracker ->
        val settings = tracker.settings
        val boxes = trackerBoxes(tracker)
        val example = isExample(tracker)
        val runs = (if (boxes.history) settings.place else settings.place.first to "") in running
        val used = Part.entries.filter { it in boxes.ticked }.map { message("settings.part.${it.key}") } + listOfNotNull(message("trackers.history").takeIf { !delivers(tracker) && boxes.history }, message(datesOf(tracker)).takeIf { boxes.dates })
        val state = listOfNotNull(
            message(if (tracker.writes) "trackers.access.write" else "trackers.access.read") to null,
            if (here.refused(settings)) message("trackers.token.refused") to "error" else when (val state = stateOf(trackers.secretOf(tracker), env, keyring!!)) {
                is SecretState.Stored -> if (state.elsewhere == null) message("trackers.token.defined") to null else message("trackers.token.elsewhere") to "error"
                is SecretState.Variable -> message("trackers.token.defined") to null
                is SecretState.Missing -> message("trackers.token.missing") to "warning"
            }.takeUnless { example },
            (message("trackers.waits") to "warning").takeIf { !runs },
        )
        val names = "product" in trackers.file
        TrackerCard(
            tracker.name, if (names) tracker.name else settings.project.ifEmpty { PROVIDER_NAMES.getValue(settings.provider) },
            listOf(PROVIDER_NAMES.getValue(settings.provider), settings.project, settings.apiUrl).filter(String::isNotEmpty).joinToString(" · "),
            message("trackers.uses", used.joinToString()), state, here.read(settings).takeIf { boxes.history }, here.reading(settings).takeIf { boxes.history }, example,
        )
    }
}

/** The section "Trackers" of the page "Settings" (settings R19): what HERMES does with each, and the ways to its page and to that which adds one. */
internal fun FlowContent.trackerSection(cards: List<TrackerCard>?) {
    h2 {
        id = TRACKERS
        +message("settings.trackers")
    }
    if (cards == null) {
        p { +message("settings.product") }
        return
    }
    div("tiles") {
        for (card in cards) section("card") {
            h3 { +card.title }
            p(SECONDARY) { +card.where }
            if (card.example) p { +message("trackers.example") } else {
                p { +card.uses }
                p {
                    card.state.forEachIndexed { index, (text, tone) ->
                        if (index > 0) +" "
                        chip(text, tone)
                    }
                }
                card.read?.let { p(SECONDARY) { +"${message("refresh.last")} "; span("mono") { +it } } }
                card.reading?.let { p(SECONDARY) { +it } }
            }
            p {
                a(href = trackerPage(card.tracker)) {
                    attributes["aria-label"] = "${message("trackers.change")}${colon()}${card.title}"
                    +message("trackers.change")
                }
            }
        }
    }
    p { a(href = ADD_TRACKER, classes = LINK_BUTTON) { +message("trackers.add") } }
}

/** The tracker [was] once the form [fields] says its keys, and its [uses], its project being the one [found] when its address was pasted (settings R22): what the page does not show stays as it is. */
private fun changed(was: JsonObject, fields: Parameters, uses: Uses, found: ProjectAddress?): JsonObject {
    // The same address keeps the way that the file writes it.
    val apiUrl = found?.apiUrl?.takeUnless { it == was.own("apiUrl").trimEnd('/') } ?: fields["v:apiUrl"].orEmpty().trim()
    var next = JsonObject(was + mapOf("name" to JsonPrimitive(fields["v:name"].orEmpty().trim()), "apiUrl" to JsonPrimitive(apiUrl)))
    fun set(key: String, value: JsonElement?) {
        next = JsonObject(if (value == null) next - key else next + (key to value))
    }
    set("project", (found?.project ?: fields["v:project"].orEmpty()).trim().trim('/').takeIf(String::isNotEmpty)?.let(::JsonPrimitive))
    next = withUses(next, uses.parts, uses.history, uses.dates, uses.writes)
    // No refresh reads requests one by one, and the page of a tracker that is not read whole yet has no such field.
    if (!trackerBoxes(next).history) set("refreshAfterHours", null)
    else fields["v:refreshAfterHours"]?.let { set("refreshAfterHours", TRACKER_KEYS.getValue("refreshAfterHours").typed(it)) }
    var context = contextOf(was)
    for (rule in ownRules(was)) {
        val text = fields["v:${rule.key}"] ?: continue
        // A field left blank is the convention of the product, but for a list that this tracker has empty.
        context = context.with(rule.ownKey.split('.'), if (fields["none:${rule.key}"] != null) NONE else rule.typed(text).takeUnless { text.isBlank() })
    }
    if (context != contextOf(was)) set("context", context.takeIf { it.isNotEmpty() })
    return next
}

/** What HERMES is to do with a tracker, as the boxes of a form say it (settings R21). */
private class Uses(val parts: Set<String>, val history: Boolean, val dates: Boolean, val writes: Boolean)

/** The boxes that "We work in it" ticks, or "We follow it": the links and what the past of its work items tells, and nothing written there. */
private fun usual(tracker: JsonObject, work: Boolean, rights: TokenRights?): Uses =
    Uses(if (work) Part.entries.map { it.key }.toSet() else setOf(Part.LINKS.key), history = true, dates = true, writes = work && rights != TokenRights.READS && delivers(tracker))

private fun usesOf(tracker: JsonObject): Uses = trackerBoxes(tracker).let { boxes ->
    // Without its history a tracker gives no date: the box says what happens once the history is read.
    Uses(boxes.ticked.map { it.key }.toSet(), boxes.history, boxes.dates || !boxes.history && tracker["dates"] != JsonPrimitive(false), tracker.writes)
}

private fun usesOf(fields: Parameters) = Uses(fields.getAll("parts").orEmpty().toSet(), fields["history"] != null, fields["dates"] != null, fields["write"] != null)

/** What one test of a tracker gave (settings R20): what it [read], or [why] it could not. */
private class Tested(val read: TrackerProbe? = null, val why: Said? = null)

/**
 * The tokens typed for a test (settings R20), which no page sends back: each stays in memory, for the one address and the role that it was typed with,
 * until its tracker is saved, [KEPT] at most.
 */
private class Drafts {
    private class Draft(val token: String, val address: String, val role: String?, val until: Instant)

    private val held = LinkedHashMap<String, Draft>()

    @Synchronized
    fun keep(token: String, address: String, role: String?): String {
        held.values.removeIf { it.until < Instant.now() }
        if (held.size >= MOST) held.remove(held.keys.first())
        return "${UUID.randomUUID()}".also { held[it] = Draft(token, address, role, Instant.now() + KEPT) }
    }

    @Synchronized
    fun of(id: String?, address: String, role: String?): String? = held[id]?.takeIf { it.address == address && it.role == role && it.until >= Instant.now() }?.token

    @Synchronized
    fun drop(id: String?) {
        held.remove(id)
    }

    private companion object {
        const val MOST = 20
        val KEPT: Duration = Duration.ofMinutes(30)
    }
}

/** In place of a key, a problem that no field of the form changes but the address. */
private const val BLOCKS = ""

/** What a form of a tracker shows (settings R20, R22): what was typed, [fields], what a press of its button found, and what it refused, [problems], each by the key that it is about, blank for none. */
private class Form(
    val print: String,
    val fields: Parameters = Parameters.Empty,
    val tracker: JsonObject? = null,
    val uses: Uses? = null,
    val draft: String? = null,
    val tested: Tested? = null,
    val problems: List<Pair<String, String>> = emptyList(),
    val said: List<String> = emptyList(),
    val rights: TokenRights? = null,
    /** Why this tracker cannot be added, whatever the rest of the form says. */
    val blocked: String? = null,
)

private fun FlowContent.problems(form: Form) {
    if (form.problems.isEmpty()) return
    p {
        role = "alert"
        chip(message("notice.failed"), "error")
        +" ${message("trackers.refused")}"
    }
    ul {
        for ((key, text) in form.problems) li {
            if (key.isEmpty()) +text else a(href = "#v:$key") { +text }
        }
    }
}

/** A field of one line, its sentence under its name, as those of the page "Settings" (settings R7). */
private fun FlowContent.line(key: String, value: String, title: String, help: String) = p("setting") {
    label {
        htmlFor = "v:$key"
        +title
    }
    small {
        id = "help:$key"
        +help
    }
    textInput(name = "v:$key") {
        id = "v:$key"
        this.value = value
        size = "70"
        attributes["aria-describedby"] = "help:$key"
    }
}

/**
 * The project of a tracker (settings R20, R22): the web address to paste, [typed] or not, what HERMES knows of it, and, folded, the fields that say it without an
 * address, those that a page [adds] first.
 */
private fun FlowContent.projectFields(form: Form, typed: String, help: String, adds: FlowContent.() -> Unit = {}) {
    val tracker = form.tracker
    line("address", typed, message("trackers.address"), help)
    tracker?.let { p { +message("trackers.found", PROVIDER_NAMES.getValue(it.own("provider")), it.own("apiUrl"), it.own("project").ifEmpty { message("trackers.found.noProject") }) } }
    details("fold") {
        if (form.problems.any { it.first in OWN_KEYS || it.first == "address" }) attributes["open"] = "open"
        summary { +message("trackers.byHand") }
        adds()
        line("apiUrl", tracker?.own("apiUrl") ?: form.fields["v:apiUrl"].orEmpty(), message("trackers.apiUrl"), message("trackers.apiUrl.help"))
        line("project", tracker?.own("project") ?: form.fields["v:project"].orEmpty(), message("trackers.project"), message("trackers.project.help"))
    }
}

/** The field of the token (settings R20), what to create for each of these [providers], and what is known of the one there is, [state]. */
private fun FlowContent.tokenField(providers: Collection<String>, state: String?) {
    p("setting") {
        label {
            htmlFor = "v:token"
            +message(if (providers.singleOrNull() == REDMINE) "trackers.key" else "trackers.token")
        }
        small {
            id = "help:token"
            for (provider in providers) span { +"${message("trackers.token.$provider")} " }
            state?.let { +it }
        }
        passwordInput(name = "v:token") {
            id = "v:token"
            attributes["autocomplete"] = "new-password"
            attributes["aria-describedby"] = "help:token"
        }
    }
}

/** What the last test gave, beside its button. */
private fun FlowContent.outcome(form: Form, viewer: Viewer?) {
    val tested = form.tested ?: return
    tested.why?.let { return lastNotice(it, viewer) }
    val read = tested.read!!
    p {
        role = "status"
        chip(message("trackers.test.done"), "done")
        +" ${if (read.name == null) message("trackers.test.answers") else message("trackers.test.read", read.name!!)}"
        read.items?.let { +" ${message("trackers.test.items", it)}" }
        +" ${message("trackers.test.${read.rights.name.lowercase()}")}"
    }
    val items = read.items ?: 0
    val tooMany = if (form.tracker!!.own("provider") == REDMINE) beyondMemory(items) else message("trackers.test.tooMany", MOST_WORK_ITEMS).takeIf { items > MOST_WORK_ITEMS }
    tooMany?.let { p { +it } }
}

/** One box and what it does (settings R21). */
private fun FlowContent.box(name: String, value: String, title: String, help: String, ticked: Boolean) = p("setting") {
    label {
        input(type = InputType.checkBox, name = name) {
            this.value = value
            id = "box:$name:$value"
            checked = ticked
            attributes["aria-describedby"] = "help:$name:$value"
        }
        +" $title"
    }
    small {
        id = "help:$name:$value"
        +help
    }
}

/** How many requests the [memory] that Java has holds on the lists of HERMES, by 5,000: Java takes a little less than the quarter of a computer that it is told to. */
internal fun requestsHeld(memory: Long = Runtime.getRuntime().maxMemory()): Int = (memory / (1L shl 30).toDouble() * REQUESTS_PER_GB / 5_000).roundToInt() * 5_000

/** That the [memory] that Java has here is short for so many [requests] on the lists of HERMES (settings R20), `null` when it is not. */
internal fun beyondMemory(requests: Int, memory: Long = Runtime.getRuntime().maxMemory()): String? {
    val gigabytes = memory / (1L shl 30).toDouble()
    val held = requestsHeld(memory)
    return if (requests <= held) null else message("trackers.test.long", held, decimal(gigabytes, 1), ceil(requests / REQUESTS_PER_GB.toDouble()).toInt())
}

/** What HERMES calls the `dates` of [tracker] (settings R19, R21). */
private fun datesOf(tracker: JsonObject) = if (delivers(tracker)) "trackers.dates" else "trackers.dates.requests"

/** The boxes of the uses of [tracker] (settings R21), ticked as [uses] says. */
private fun FlowContent.usesFields(tracker: JsonObject, uses: Uses) {
    fieldSet {
        id = "v:parts"
        legend { +message("trackers.uses.legend") }
        fun part(part: Part) = box("parts", part.key, message("settings.part.${part.key}"), message("settings.part.${part.key}.help"), part.key in uses.parts)
        // What requests are read for comes first.
        val first = if (delivers(tracker)) Part.entries else listOf(Part.LINKS)
        first.forEach(::part)
        if (!delivers(tracker)) box("history", "yes", message("trackers.history"), message("trackers.history.help"), uses.history)
        // What a request gets is a chance and a "probably not before", never an end (machine-learning R71).
        val dates = datesOf(tracker)
        box("dates", "yes", message(dates), message("$dates.help"), uses.dates)
        (Part.entries - first.toSet()).forEach(::part)
    }
    fieldSet {
        id = "v:access"
        legend { +message("trackers.write.legend") }
        box("write", "yes", message("trackers.write"), message(if (delivers(tracker)) "trackers.write.help" else "trackers.write.requests"), uses.writes)
    }
}

private fun FlowContent.nameField(value: String, help: String = message("trackers.name.help")) = line("name", value, message("trackers.name"), help)

/** The page that adds a tracker (settings R20, R21): its address and its token, then, once they are known, all the rest. */
private fun HTML.addPage(viewer: Viewer?, form: Form) {
    val tracker = form.tracker
    val fields = form.fields
    pageHead(message("trackers.add.pageTitle"))
    page("/settings", viewer, top = true) {
        h1 { +message("trackers.add") }
        problems(form)
        form(action = ADD_TRACKER, method = FormMethod.post) {
            hiddenInput(name = "file") { value = form.print }
            form.draft?.let { hiddenInput(name = "draft") { value = it } }
            // What the rest of the form was filled in for: another address fills it in again.
            tracker?.let { hiddenInput(name = "known") { value = known(it) } }
            form.rights?.let { hiddenInput(name = "rights") { value = it.name } }
            hiddenInput(name = "read") { value = fields["v:address"].orEmpty() }
            projectFields(form, fields["v:address"].orEmpty(), message("trackers.address.help")) {
                p("setting") {
                    label {
                        htmlFor = "v:provider"
                        +message("trackers.provider")
                    }
                    select {
                        id = "v:provider"
                        name = "v:provider"
                        option { value = ""; +"–" }
                        for ((key, title) in PROVIDER_NAMES) option {
                            value = key
                            selected = key == (tracker?.own("provider") ?: fields["v:provider"])
                            +title
                        }
                    }
                }
            }
            tokenField(tracker?.let { listOf(it.own("provider")) } ?: PROVIDER_NAMES.keys, message("trackers.token.kept").takeIf { form.draft != null })
            p { button(type = ButtonType.submit, name = "do", classes = MAIN_BUTTON.takeIf { tracker == null }) { value = "test"; +message("trackers.test") } }
            outcome(form, viewer)
            form.blocked?.let {
                p {
                    role = "alert"
                    +it
                }
            }
            if (tracker != null && form.uses != null && form.blocked == null) {
                nameField(tracker.name)
                p { +message("trackers.start") }
                p("actions") {
                    for (way in listOf("work", "follow")) {
                        val chosen = usual(tracker, way == "work", form.rights).let { it.parts == form.uses.parts && it.dates == form.uses.dates && (delivers(tracker) || it.history == form.uses.history) }
                        button(type = ButtonType.submit, name = "do") {
                            value = way
                            attributes["aria-pressed"] = "$chosen"
                            +"${if (chosen) "✓ " else ""}${message("trackers.start.$way")}"
                        }
                    }
                }
                usesFields(tracker, form.uses)
                for (sentence in form.said) p { +sentence }
                p("stay") { button(type = ButtonType.submit, name = "do", classes = MAIN_BUTTON) { value = "add"; +message("trackers.add.submit") } }
            }
        }
        p { a(href = "/settings#$TRACKERS") { +message("trackers.back") } }
    }
}

private fun known(tracker: JsonObject) = listOf("provider", "apiUrl", "project").joinToString(" ") { tracker.own(it) }

/** The page of one tracker (settings R22): what the page that adds one asks, filled in, then its own conventions, those of [shared] beside each. */
private fun HTML.trackerPage(viewer: Viewer?, name: String, form: Form, shared: JsonObject, state: String, variable: String?, labels: String?, renamed: String?, alone: Boolean) {
    val tracker = form.tracker!!
    val delivers = delivers(tracker)
    val problems = form.problems.groupBy({ it.first }, { it.second })
    pageHead(message("trackers.pageTitle", name))
    page("/settings", viewer, top = true) {
        h1 { +message("trackers.heading", name) }
        problems(form)
        form(action = trackerPage(name), method = FormMethod.post) {
            hiddenInput(name = "file") { value = form.print }
            form.draft?.let { hiddenInput(name = "draft") { value = it } }
            projectFields(form, "", message(if (tracker.own("project").isEmpty()) "trackers.address.missing" else "trackers.address.change"))
            tokenField(listOf(tracker.own("provider")), if (form.draft != null) message("trackers.token.kept") else state)
            p { button(type = ButtonType.submit, name = "do") { value = "test"; +message("trackers.test") } }
            outcome(form, viewer)
            h2 { +message("trackers.uses.heading") }
            nameField(tracker.name, if (variable == null) message("trackers.name.help") else message("trackers.name.variable", variable))
            usesFields(tracker, form.uses!!)
            renamed?.let { p { +it } }
            if (trackerBoxes(tracker).history) field(TRACKER_KEYS.getValue("refreshAfterHours"), tracker.own("refreshAfterHours"), problems["refreshAfterHours"].orEmpty())
            h2 { +message("trackers.context") }
            val itsRules = ownRules(tracker)
            if (!delivers) p { +message("trackers.context.requests") }
            if (itsRules.any { it.isShared(tracker) }) p { +message("trackers.context.help") }
            labels?.let { p { a(href = it) { +message("labels.link") } } }
            val own = contextOf(tracker)
            for ((section, rules) in itsRules.groupBy { rule -> rule.ownKey.substringBefore('.', "") }) details("fold") {
                if (rules.any { it.key in problems }) attributes["open"] = "open"
                summary {
                    +section.ifEmpty { message("settings.general") }
                    val said = rules.count { own.at(it.ownKey) != null }
                    if (said > 0) span(SECONDARY) { +" ${message("trackers.context.own", said)}" }
                }
                for (rule in rules) {
                    val value = own.at(rule.ownKey)
                    val asProduct = rule.isShared(tracker)
                    val beside = if (asProduct) fieldValue(shared, rule).lines().joinToString() else ""
                    field(rule, fieldValue(own, ProfileRule(rule.ownKey, rule.type, required = false)), problems[rule.key].orEmpty(), blank = message(if (asProduct) "trackers.context.blank" else "settings.default")) {
                        if (beside.isNotEmpty()) span(SECONDARY) { +message("trackers.context.shared", beside) }
                        if (asProduct && rule.type == ValueType.STRINGS && (rule.minItems ?: 0) == 0 && (beside.isNotEmpty() || value == NONE)) label {
                            input(type = InputType.checkBox, name = "none:${rule.key}") { checked = value == NONE }
                            +" ${message("trackers.context.none")}"
                        }
                    }
                }
            }
            for (key in own.keys.filter { key -> key in setOf("priorityRanks", "equivalents") }) p { code { +key }; +" ${message("trackers.context.inFile")}" }
            p("stay") { button(type = ButtonType.submit, name = "do", classes = MAIN_BUTTON) { value = "save"; +message("trackers.save") } }
        }
        p { if (alone) +message("trackers.takeOut.last") else a(href = "${trackerPage(name)}/$TAKE_OUT") { +message("trackers.takeOut") } }
        p { a(href = "/settings#$TRACKERS") { +message("trackers.back") } }
    }
}

/** A list that a tracker has empty where the product fills it. */
private val NONE = JsonArray(emptyList())

/** The key of this rule in the context of a tracker. */
private val ProfileRule.ownKey get() = key.removePrefix("requestTracker.")

/** What taking the tracker [name] out leaves and stops (settings R23), before it is done. */
private fun HTML.takeOutPage(viewer: Viewer?, name: String, form: Form) {
    pageHead(message("trackers.takeOut.pageTitle", name))
    page("/settings", viewer, top = true) {
        h1 { +message("trackers.takeOut.heading", name) }
        problems(form)
        p { +message(if (delivers(form.tracker!!)) "trackers.takeOut.stops" else "trackers.takeOut.stopsRequests") }
        p { +message("trackers.takeOut.stays") }
        for (sentence in form.said) p { +sentence }
        form(action = "${trackerPage(name)}/$TAKE_OUT", method = FormMethod.post, classes = "actions") {
            hiddenInput(name = "file") { value = form.print }
            button(type = ButtonType.submit) { +message("trackers.takeOut.submit", name) }
            a(href = trackerPage(name), classes = LINK_BUTTON) { +message("trackers.takeOut.keep") }
        }
    }
}

/** Why a tracker was not written: [why], or the [problems] of the profile that a start would refuse. */
private class Refusal(val status: HttpStatusCode, val why: String? = null, val problems: List<String> = emptyList())

/** The pages of the trackers (settings R19 to R25), whose changes are [saving]'s and whose result the [notice] of "Settings" says. */
internal fun Application.trackerPages(saving: Saving, notice: Notice, here: TrackersHere) {
    val drafts = Drafts()

    /** The trackers of the file, unless this call has no such page: in a demo, for a form of another site, or with a file that "Settings" cannot read. */
    suspend fun ApplicationCall.trackers(sends: Boolean = false): Trackers? {
        if (sends && fromAnotherSite()) return null.also { respond(HttpStatusCode.Forbidden) }
        if (saving.file == null || saving.keyring == null) return null.also { respond(HttpStatusCode.NotFound) }
        return withContext(Dispatchers.IO) { saving.trackers() } ?: null.also { seeOther("/settings") }
    }

    /** The address where a token is sent, as the keyring keeps it (R17). */
    fun DeliveryTrackerSettings.secretAddress() = Secret("", "", "", provider, apiUrl).address

    /** The token to try or to store for the tracker at [address]: the one typed, that of the last test, or, to try, the [stored] one, which goes to its own address only (R17). */
    fun tokenFor(fields: Parameters, address: String, viewer: Viewer?, stored: Secret? = null): String? =
        fields["v:token"].asSecret() ?: drafts.of(fields["draft"], address, viewer?.role)
            ?: stored?.takeIf { it.address == address }?.let { secret -> saving.env[secret.variable].asSecret() ?: runCatching { saving.keyring!!.given(secret) }.getOrNull()?.takeIf { it.goesTo(address) }?.secret }

    /** Reads the tracker once (R20); what stops it is said with the words of a refresh. */
    suspend fun test(settings: DeliveryTrackerSettings, token: String?): Tested = try {
        val client = here.client(settings.apiUrl)
        try {
            Tested(client.probe(settings.provider, settings.apiUrl, settings.project, token.orEmpty()))
        } finally {
            client.close()
        }
    } catch (e: TrackerException) {
        // The fields that the advice speaks of are on this page.
        val answer = " (${e.message})".takeUnless { e.reason is TrackerError.NoToken }.orEmpty()
        val advice = whatToDo(settings, e.reason) { "" }?.let { Advice(it.text + answer, it.place.takeIf { _ -> it.right == null }) }
        Tested(why = Said(if (advice == null) message("trackers.test.failed", e.message.orEmpty()) else message("trackers.test.unread"), failed = true, listOfNotNull(advice)))
    } catch (e: NetworkException) {
        Tested(why = Said(message("trackers.test.failed", e.message.orEmpty()), failed = true))
    }

    /** What the web address [typed] says, `null` when it names no project (R20). */
    suspend fun pasted(typed: String): ProjectAddress? {
        val first = projectAddresses(typed).firstOrNull() ?: return null
        return try {
            val client = here.client(first.apiUrl)
            try { client.projectAddress(typed) } finally { client.close() }
        } catch (e: NetworkException) {
            first // The test says what is wrong with the network.
        }
    }

    /** What the address typed says, or the fields under it (R20); a problem in its place when neither names a tracker. */
    suspend fun addressOf(fields: Parameters): Pair<ProjectAddress?, Pair<String, String>?> {
        val typed = fields["v:address"].orEmpty().trim()
        if (typed.isNotEmpty() && typed != fields["read"]) return pasted(typed).let { it to ("address" to message("trackers.problem.address")).takeIf { _ -> it == null } }
        val by = ProjectAddress(fields["v:provider"].orEmpty(), fields["v:apiUrl"].orEmpty().trim().trimEnd('/'), fields["v:project"].orEmpty().trim().trim('/'))
        return when {
            by.provider !in PROVIDER_NAMES -> null to ("address" to message("trackers.problem.address"))
            !ADDRESS_OF_AN_API.matches(by.apiUrl) -> null to ("apiUrl" to message("trackers.problem.apiUrl"))
            by.project.isEmpty() && by.provider != REDMINE -> null to ("project" to message("trackers.problem.project"))
            else -> by to null
        }
    }

    /** What keeps [tracker] out of the list beside the [others], in the words of the page; the reading of the profile says the rest. */
    fun refusals(tracker: JsonObject, others: List<JsonObject>): List<Pair<String, String>> {
        val boxes = trackerBoxes(tracker)
        val parts = boxes.ticked
        val whole = boxes.history
        val list = others + tracker
        return listOfNotNull(
            ("name" to message("trackers.problem.name")).takeUnless { Regex("[a-z0-9-]{1,16}").matches(tracker.name) },
            ("name" to message("trackers.problem.taken", tracker.name)).takeIf { others.any { it.name == tracker.name } },
            others.find { it.settings.place == tracker.settings.place }?.let { BLOCKS to message("trackers.problem.same", it.name) },
            ("project" to message("trackers.problem.project")).takeIf { tracker.own("project").isEmpty() && whole },
            ("parts" to message("trackers.problem.parts")).takeIf { parts.isEmpty() },
            ("parts" to message("trackers.problem.history")).takeIf { !whole && parts.any { it != Part.LINKS } },
            (BLOCKS to message("trackers.problem.most", MAX_TRACKERS)).takeIf { list.size > MAX_TRACKERS },
            (BLOCKS to message("trackers.problem.requests")).takeIf { list.count { !delivers(it) } > 1 },
            ("parts" to message("trackers.problem.links")).takeIf { list.unlinked },
        ) + if (whole) emptyList() else ownRules(tracker).filter { it.isShared(tracker) && contextOf(tracker).at(it.ownKey) != null }.map { it.key to message("trackers.problem.ownHistory") }
    }

    /** What the history of the requests of [tracker] changes to the names of the only other tracker, one of [all] (product R77), `null` when they have changed already. */
    fun renamed(tracker: JsonObject, all: List<JsonObject>): String? =
        all.singleOrNull(::delivers)?.takeIf { !trackerBoxes(tracker).history }?.let { message("trackers.renamed", it.name) }

    /** What [refusal] says, for the [tracker] at [index] of the list: each problem of the reading of a profile by the field of its key. */
    fun problemsOf(refusal: Refusal, tracker: JsonObject, index: Int): List<Pair<String, String>> = listOfNotNull(refusal.why?.let { "" to it }) + refusal.problems.map { problem ->
        val key = problem.substringBefore(": ")
        val own = key.removePrefix("product.trackers[$index].")
        when {
            own == key -> "" to problem
            problem.endsWith(": needs the access write") -> "access" to message("trackers.problem.section")
            own.startsWith("context.") -> ownRules(tracker).find { it.ownKey == own.removePrefix("context.").replace(Regex("\\[\\d+]$"), "") }?.key.orEmpty() to problem.removePrefix("product.trackers[$index].context.")
            else -> own to problem.removePrefix("product.trackers[$index].")
        }
    }

    /**
     * Writes [next] in place of the file of [trackers] (R24, R25), its secrets going with their trackers, [token] being the secret [of] one, and that of the one [forgotten] with none; what
     * refuses it, or nothing once it is written, which the page "Settings" says with [done]. The file must still be the one that the page was shown for, [print].
     */
    suspend fun keep(
        trackers: Trackers, print: String?, next: JsonObject, token: String? = null, of: (Product) -> Secret? = { null }, named: (String) -> String = { it }, forgotten: Secret? = null, done: ((Boolean) -> String)? = null,
    ): Refusal? = saving.turn.withLock {
        withContext(Dispatchers.IO) {
            if (print != trackers.print || saving.trackers()?.print != print) return@withContext Refusal(HttpStatusCode.Conflict, message("trackers.problem.changed"))
            val before = saving.secrets()
            val kept = saving.keep(next)
            kept.why?.let { return@withContext Refusal(HttpStatusCode.BadRequest, it) }
            if (kept.problems.isNotEmpty()) return@withContext Refusal(HttpStatusCode.BadRequest, problems = kept.problems)
            val after = parseProduct("$next")
            val moved = moves(trackers, after, named)
            val secret = of(after)
            val fields = Parameters.build {
                if (secret != null && token != null) {
                    append(secret.field, token)
                    secret.place?.let { append("for:${secret.field}", it) }
                }
                forgotten?.let { append("clear:${it.field}", "yes") }
            }
            val said = if (done == null) saving.save(fields, before, kept.written, moves = moved) else saving.save(fields, before, kept.written, moves = moved, done = done)
            notice.set(Said((listOf(said.text) + saving.variables(moved)).joinToString(" "), said.failed, addressAdvice(after)))
            null
        }
    }

    routing {
        get(ADD_TRACKER) {
            val trackers = call.trackers() ?: return@get
            call.respondHtml { addPage(call.viewer, Form(trackers.print)) }
        }
        post(ADD_TRACKER) {
            val trackers = call.trackers(sends = true) ?: return@post
            val fields = call.receiveParameters()
            val (address, unread) = addressOf(fields)
            if (address == null) return@post call.respondHtml(HttpStatusCode.BadRequest) { addPage(call.viewer, Form(trackers.print, fields, problems = listOf(unread!!))) }
            val pressed = fields["do"]
            val requests = address.provider == REDMINE
            val bare = JsonObject(
                listOfNotNull(("role" to JsonPrimitive("requests")).takeIf { requests }).toMap() + mapOf("provider" to JsonPrimitive(address.provider), "apiUrl" to JsonPrimitive(address.apiUrl)) +
                    listOfNotNull(("project" to JsonPrimitive(address.project)).takeIf { address.project.isNotEmpty() }),
            )
            // That of the example leaves its place.
            val others = trackers.all.filterNot { isExample(it) && delivers(it) != requests }
            // The rest of the form was filled in for this address, or is filled in now.
            val same = fields["known"] == known(bare)
            val name = fields["v:name"]?.trim()?.takeIf { same } ?: proposedName(bare, others.map { it.name }.toSet())
            val tracker = JsonObject(mapOf("name" to JsonPrimitive(name)) + bare)
            val secret = tracker.settings.secretAddress()
            val token = withContext(Dispatchers.IO) { tokenFor(fields, secret, call.viewer) }
            val tested = if (pressed == "test") test(tracker.settings, token) else null
            val rights = tested?.read?.rights ?: TokenRights.entries.find { same && it.name == fields["rights"] }
            // The token typed waits for the next press, since no page sends it back.
            val draft = fields["v:token"].asSecret()?.let { drafts.keep(it, secret, call.viewer?.role) } ?: fields["draft"].takeIf { token != null }
            val uses = when {
                pressed == "work" || pressed == "follow" -> usual(tracker, pressed == "work", rights)
                // The first real tracker of a profile is the one that its team works in; one more is there to be followed.
                !same -> usual(tracker, !requests && others.none(::delivers), rights)
                else -> usesOf(fields)
            }
            val built = withUses(tracker, uses.parts, uses.history, uses.dates, uses.writes)
            val next = adding(trackers.file, built)
            val planned = runCatching { parseProduct("$next") }.getOrNull()
            val said = listOfNotNull(
                others.singleOrNull(::delivers)?.takeIf { "product" !in trackers.file && !requests }?.let { message("trackers.named", it.name) },
                renamed(tracker, others),
                planned?.takeIf { token == null }?.let { message("trackers.noToken", it.secretOf(name).variable) },
            ) + planned?.let { saving.variables(moves(trackers, it)) }.orEmpty()
            val refused = refusals(built, others)
            // What no field of the rest can change is said in its place.
            val blocked = refused.firstOrNull { it.first == BLOCKS }?.second
            suspend fun answer(status: HttpStatusCode, problems: List<Pair<String, String>> = emptyList()) =
                call.respondHtml(status) { addPage(call.viewer, Form(trackers.print, fields, tracker, uses, draft, tested, problems, said, rights, blocked)) }
            if (pressed != "add") return@post answer(HttpStatusCode.OK)
            if (refused.isNotEmpty()) return@post answer(HttpStatusCode.BadRequest, refused.filter { it.first != BLOCKS })
            keep(trackers, fields["file"], next, token, { it.secretOf(name) }) { message("trackers.added", name) }?.let { return@post answer(it.status, problemsOf(it, built, trackersIn(next).lastIndex)) }
            drafts.drop(fields["draft"])
            call.seeOther("/settings")
        }

        /** The page of the tracker called [name], as [form] says it. */
        suspend fun ApplicationCall.answer(status: HttpStatusCode, trackers: Trackers, name: String, form: Form) {
            val was = trackers.named(name)!!
            val secret = trackers.secretOf(was)
            val found = withContext(Dispatchers.IO) { stateOf(secret, saving.env, saving.keyring!!) }
            val state = when (found) {
                SecretState.Variable -> message("trackers.token.byVariable", secret.variable)
                is SecretState.Stored -> found.elsewhere?.let { secret.elsewhere(it) } ?: message("trackers.token.stored")
                is SecretState.Missing -> message("trackers.token.none")
            }
            // The words of its labels are those of a tracker that HERMES has read.
            val labels = saving.product.read.map { it.deliveryTracker }.find { it.place == was.settings.place }?.let { LABELS_PAGE + if (it.name.isEmpty() || saving.product.read.size == 1) "" else "?tracker=${it.name}" }
            respondHtml(status) { trackerPage(viewer, name, form, trackers.listed, state, secret.variable.takeIf { secret.of != null && found is SecretState.Variable }, labels, renamed(was, trackers.all), alone = delivers(was) && trackers.all.count(::delivers) == 1) }
        }
        get("/settings/trackers/{name}") {
            val trackers = call.trackers() ?: return@get
            val name = call.parameters["name"].orEmpty()
            val tracker = trackers.named(name) ?: return@get call.respond(HttpStatusCode.NotFound)
            call.answer(HttpStatusCode.OK, trackers, name, Form(trackers.print, tracker = tracker, uses = usesOf(tracker)))
        }
        post("/settings/trackers/{name}") {
            val trackers = call.trackers(sends = true) ?: return@post
            val name = call.parameters["name"].orEmpty()
            val was = trackers.named(name) ?: return@post call.respond(HttpStatusCode.NotFound)
            val fields = call.receiveParameters()
            val uses = usesOf(fields)
            val typedAddress = fields["v:address"].orEmpty().trim()
            val found = if (typedAddress.isEmpty()) null else pasted(typedAddress)
            val unread = when {
                typedAddress.isEmpty() || found?.provider == was.own("provider") -> null
                found == null -> message("trackers.problem.address")
                else -> message("trackers.problem.provider", PROVIDER_NAMES.getValue(found.provider), PROVIDER_NAMES.getValue(was.own("provider")))
            }
            val built = changed(was, fields, uses, found.takeIf { unread == null })
            val address = built.settings.secretAddress()
            val typed = withContext(Dispatchers.IO) { tokenFor(fields, address, call.viewer) }
            val draft = fields["v:token"].asSecret()?.let { drafts.keep(it, address, call.viewer?.role) } ?: fields["draft"].takeIf { typed != null }
            val refused = listOfNotNull(unread?.let { "address" to it }) + refusals(built, trackers.all - was) + listOf("apiUrl" to message("trackers.problem.apiUrl")).filterNot { ADDRESS_OF_AN_API.matches(built.own("apiUrl")) }
            suspend fun answer(status: HttpStatusCode, problems: List<Pair<String, String>>, tested: Tested? = null) =
                call.answer(status, trackers, name, Form(trackers.print, fields, built, uses, draft, tested, problems))
            if (fields["do"] == "test") {
                val wrong = refused.filter { it.first in setOf("address", "project", "apiUrl") }
                if (wrong.isNotEmpty()) return@post answer(HttpStatusCode.BadRequest, wrong)
                val token = typed ?: withContext(Dispatchers.IO) { tokenFor(fields, address, call.viewer, trackers.secretOf(was)) }
                return@post answer(HttpStatusCode.OK, emptyList(), test(built.settings, token))
            }
            if (refused.isNotEmpty()) return@post answer(HttpStatusCode.BadRequest, refused)
            val index = trackers.all.indexOf(was)
            // A page saved as it was leaves the file as its owner wrote it.
            val next = if (built == was) trackers.file else withTrackers(trackers.listed, trackers.all.toMutableList().also { it[index] = built })
            keep(trackers, fields["file"], next, typed, { if (built == was) trackers.secretOf(was) else it.secretOf(built.name) }, { if (it == name) built.name else it })
                ?.let { return@post answer(it.status, problemsOf(it, built, index)) }
            drafts.drop(fields["draft"])
            call.seeOther("/settings")
        }
        get("/settings/trackers/{name}/$TAKE_OUT") {
            val trackers = call.trackers() ?: return@get
            val name = call.parameters["name"].orEmpty()
            val tracker = trackers.named(name) ?: return@get call.respond(HttpStatusCode.NotFound)
            val next = trackers.without(name) ?: return@get call.seeOther(trackerPage(name))
            val said = saving.variables(moves(trackers, parseProduct("$next")))
            call.respondHtml { takeOutPage(call.viewer, name, Form(trackers.print, tracker = tracker, said = said)) }
        }
        post("/settings/trackers/{name}/$TAKE_OUT") {
            val trackers = call.trackers(sends = true) ?: return@post
            val name = call.parameters["name"].orEmpty()
            val tracker = trackers.named(name) ?: return@post call.respond(HttpStatusCode.NotFound)
            val next = trackers.without(name) ?: return@post call.seeOther(trackerPage(name))
            suspend fun answer(status: HttpStatusCode, problem: String) = call.respondHtml(status) { takeOutPage(call.viewer, name, Form(trackers.print, tracker = tracker, problems = listOf("" to problem))) }
            val left = trackersIn(next)
            if (left.unlinked) return@post answer(HttpStatusCode.BadRequest, message("trackers.problem.links"))
            keep(trackers, call.receiveParameters()["file"], next, forgotten = trackers.secretOf(tracker)) { message("trackers.takenOut", name) }
                ?.let { return@post answer(it.status, it.why ?: it.problems.joinToString("; ")) }
            call.seeOther("/settings")
        }
    }
}
