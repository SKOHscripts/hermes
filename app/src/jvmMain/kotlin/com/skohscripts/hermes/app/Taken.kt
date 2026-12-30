package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.product.ItemRef
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.queues.TakenItem
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receiveParameters
import io.ktor.server.request.uri
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.FormMethod
import kotlinx.html.InputType
import kotlinx.html.a
import kotlinx.html.button
import kotlinx.html.div
import kotlinx.html.form
import kotlinx.html.hiddenInput
import kotlinx.html.id
import kotlinx.html.input
import kotlinx.html.label
import kotlinx.html.p
import kotlinx.html.span
import java.time.LocalDate

/** The address that takes a work item in "To do" or gives it back, and the place of the panel there (work-queues R43). */
internal const val TAKEN_PAGE = "/to-do/taken"
internal const val TAKEN_ANCHOR = "taken"

/** Whether "To do" holds of this tracker only what a person takes there: its parts leave the queues out (work-queues R43). */
internal val Reached.takenOnly: Boolean get() = Part.QUEUES !in profile.deliveryTracker.parts

/** Those of the product where its team does not work (insights R15): not in "To do", when another tracker is. */
internal val List<Reached>.onlyFollowed: Set<Reached> get() = filter { it.takenOnly }.toSet().takeIf { it.size < size }.orEmpty()

/** Those of these [numbers] that the request tracker of the product holds, when HERMES reads it whole (product R77), each with its name. */
internal fun LocalStore.requestsOf(trackers: List<Reached>, numbers: Set<Long>): Map<Long, Pair<ItemRef, WorkItem>> {
    val of = trackers.firstOrNull { it.profile.deliveryTracker.followed }
    return of?.profile?.deliveryTracker?.let { workItems(it.apiUrl, it.project, numbers) }.orEmpty().associate { it.number to (of!!.ref(it.number) to it) }
}

/** Why a work item that was taken has left "To do" (work-queues R43): only [CLOSED] is what was expected, and is said once. */
internal enum class Departure { CLOSED, MOVED, GONE, NOT_READ }

/** A work item that was taken and has left the list: [why], and where it is now when it [moved]. */
internal class LeftItem(val taken: TakenItem, val why: Departure, val moved: ItemRef? = null)

/**
 * What a person took in "To do" (work-queues R43): what is [here], by tracker and number, with the work items that the [cached] gives of each of these trackers,
 * and what [left]; [product] is every tracker.
 */
internal class Taken(val here: Map<Reached, Map<Long, TakenItem>>, val left: List<LeftItem>, private val cached: Map<Reached, List<WorkItem>>, private val product: List<Profile>) {
    /** Those of the [trackers] that "To do" shows: the ones whose parts hold it, and the ones that somebody took a work item from. */
    fun shown(trackers: List<Reached>): List<Reached> = trackers.filter { !it.takenOnly || it in here }

    /** The work items of the tracker [of] as the pages read them, from the cache of [store] when this has not read them: of one that no page lists, what was taken and what something ties (storage R38). */
    fun items(of: Reached, store: LocalStore): List<WorkItem> = cached[of] ?: if (of.isListed) store.workItemsOf(of) else of.counted(store.tiedItems(of, product))

    /** The work item of the tracker [of] that [one] stands for, as it is now. */
    fun item(of: Reached, one: TakenItem): WorkItem? = cached[of]?.firstOrNull { it.number == one.item.number }
}

/** What a person took from those [trackers] of the product that are not in "To do", as the cache holds it now (work-queues R43); a tracker never read says nothing of what was taken from it. */
internal fun LocalStore.taken(trackers: List<Reached>): Taken {
    val here = mutableMapOf<Reached, MutableMap<Long, TakenItem>>()
    val left = mutableListOf<LeftItem>()
    val cached = mutableMapOf<Reached, List<WorkItem>>()
    val product = trackers.map { it.profile }
    val all = takenItems()
    /** Of a tracker that no page lists, what was taken, and what its texts name: a blocker there is one of these (storage R38). */
    fun read(of: Reached): List<WorkItem> {
        if (of.isListed) return cachedItems(of)
        val numbers = all.map { it.item }.filter { of.address(it.number) == it }.map { it.number }.toSet()
        val settings = of.profile.deliveryTracker
        return tiedItems(of, product, numbers + workItems(settings.apiUrl, settings.project, numbers).flatMap { NUMBER.findAll(it.description) }.map { it.value.toLong() })
    }
    for (one in all) {
        val number = one.item.number
        val of = trackers.firstOrNull { it.address(number) == one.item }
        if (of == null) left += LeftItem(one, Departure.NOT_READ)
        if (of == null || !of.takenOnly || refreshTime(of.profile.deliveryTracker) == null) continue
        val item = cached.getOrPut(of) { read(of) }.firstOrNull { it.number == number }
        if (item?.state == WorkItemState.OPEN) {
            here.getOrPut(of) { mutableMapOf() }[number] = one
            continue
        }
        val moved = movedTo(of.profile, product)[number]
        left += LeftItem(one, if (moved != null) Departure.MOVED else if (item != null) Departure.CLOSED else Departure.GONE, moved)
    }
    return Taken(here, left, cached.mapValues { (of, items) -> of.counted(items) }, product)
}

/** A number in a text, one that a work item may have. */
private val NUMBER = Regex("(?<!\\d)\\d{1,18}(?!\\d)")

/** "lib#12 “Export the report”", as it was when it was taken. */
private val TakenItem.named: String get() = message("taken.named", "$tracker#${item.number}", title)

/** "taken on 2026-12-30 by lead", without the role while none signs in (work-queues R43). */
internal fun TakenItem.said(): String = if (role == null) message("taken.on", day) else message("taken.by", day, role.orEmpty())

/** What names it in a form, whatever the profile calls its tracker now. */
private val TakenItem.key: String get() = "${item.tracker} ${item.project}#${item.number}"

/**
 * What a page needs to put a work item in "To do" (work-queues R43): the names of the trackers whose work items are [taken] one by one, each with the
 * numbers that are there, and the address of the page to come [back] to.
 */
internal class Taking(private val taken: Map<String?, Set<Long>>, private val back: String) {
    /** Whether the page has something to say of [ref], whose work item is the [item] of the cache. */
    fun offers(ref: ItemRef, item: WorkItem?): Boolean = item?.state == WorkItemState.OPEN && ref.tracker in taken

    /**
     * "Put in “To do”" beside the work item [ref], or that it is there; nothing beside one that is closed, or of a tracker whose work items are all there. The button has a form of its
     * own, or is one of those of the [shared] one, as a form holds no other.
     */
    fun offer(on: FlowContent, ref: ItemRef, item: WorkItem?, shared: Boolean = false) = with(on) {
        fun FlowContent.take(name: String, value: String) = button(type = ButtonType.submit, name = name) {
            this.value = value
            if (shared) attributes["form"] = TAKE
            attributes["aria-label"] = message("taken.take.label", "$ref")
            +message("taken.take")
        }
        if (!offers(ref, item)) return@with
        if (ref.number in taken.getValue(ref.tracker)) {
            +" "
            a(href = "/to-do#$TAKEN_ANCHOR") { +message("taken.there") }
        }
        else if (shared) take("item", "$ref")
        else form(action = TAKEN_PAGE, method = FormMethod.post) {
            hiddenInput(name = "item") { value = "$ref" }
            hiddenInput(name = "back") { value = back }
            take("answer", TAKE)
        }
    }

    /** The one form of the buttons of a table that stands in another form. */
    fun shared(on: FlowContent) = on.form(action = TAKEN_PAGE, method = FormMethod.post) {
        id = TAKE
        hiddenInput(name = "answer") { value = TAKE }
        hiddenInput(name = "back") { value = back }
    }
}

private const val TAKE = "take"
private const val GIVE_BACK = "back"

/** What the page of this call offers of the [trackers] of the product; `null` for who may not write, and when all their work items are in "To do" (work-queues R43). */
internal fun ApplicationCall.taking(trackers: List<Reached>, store: LocalStore): Taking? {
    val of = trackers.filter { it.takenOnly }.takeIf { it.isNotEmpty() && writes } ?: return null
    val there = store.takenItems().map { it.item }
    return Taking(of.associate { one -> one.name to there.filter { one.address(it.number) == it }.map { it.number }.toSet() }, request.uri)
}

/** "lib#12 or desk#12". */
private fun eitherOf(refs: List<ItemRef>): String = refs.joinToString(" ${message("taken.or")} ")

/** Takes a work item of the [trackers] in "To do", or gives it back, which HERMES alone keeps, in [store] (work-queues R43). */
internal fun Route.takenRoute(trackers: List<Reached>, store: LocalStore, notice: Notice, today: () -> LocalDate) = post(TAKEN_PAGE) {
    if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
    val form = call.receiveParameters()
    val asked = form["item"].orEmpty().trim()
    withContext(Dispatchers.IO) {
        if (form["answer"] == GIVE_BACK) {
            store.takenItems().firstOrNull { it.key == asked }?.let { store.giveBack(it.item) }
            return@withContext
        }
        val ref = ItemRef.parse(asked)
        val outside = trackers.filter { it.takenOnly }
        // Without the name of a tracker, the one that has this number open.
        val found = outside.filter { ref != null && (ref.tracker == null || it.name == ref.tracker) }.mapNotNull { one ->
            val settings = one.profile.deliveryTracker
            store.workItems(settings.apiUrl, settings.project, setOf(ref!!.number)).firstOrNull { it.state == WorkItemState.OPEN }?.let { one to it }
        }
        val (of, item) = found.singleOrNull() ?: return@withContext notice.set(
            if (found.isNotEmpty()) message("taken.several", "${ref!!.number}", eitherOf(found.map { (one) -> one.ref(ref.number) }))
            else message("taken.unknown", asked) + if (outside.any { it.name != null && it.name == ref?.tracker }) "" else " ${message("taken.write", eitherOf(outside.map { it.ref(12) }))}",
            failed = true,
        )
        store.take(TakenItem(of.address(item.number), of.profile.deliveryTracker.name, item.title, call.viewer?.role, "${today()}"))
        notice.set(message("taken.done", "${of.ref(item.number)}"))
    }
    // A page of HERMES, and no address of another site.
    call.seeOther(form["back"]?.takeIf { it.startsWith("/") && !it.startsWith("//") && '\\' !in it } ?: "/to-do#$TAKEN_ANCHOR")
}

/** What was taken and has left the list, above the figures of "To do" (work-queues R43); with the button that ends it for who [writes], but for one that is closed, said once. */
internal fun FlowContent.leftItems(left: List<LeftItem>, writes: Boolean) = left.forEach { one ->
    div("offered") {
        span { +"${one.taken.named}, ${one.taken.said()}, ${if (one.moved == null) message("taken.left.${one.why}") else message("taken.left.${one.why}", "${one.moved}")}" }
        if (writes && one.why != Departure.CLOSED) giveBack(one.taken, message("taken.forget"))
    }
}

private fun FlowContent.giveBack(one: TakenItem, text: String) = form(action = TAKEN_PAGE, method = FormMethod.post) {
    hiddenInput(name = "item") { value = one.key }
    button(type = ButtonType.submit, name = "answer") {
        value = GIVE_BACK
        attributes["aria-label"] = "$text${colon()}${one.named}"
        +text
    }
}

/** The panel of the work items taken one by one from the trackers of these [names] (work-queues R43), those of the list being [taken]; its forms for who [writes]. */
internal fun FlowContent.takenPanel(taken: Taken, names: List<String?>, writes: Boolean) {
    val rows = taken.here.flatMap { (of, those) -> those.map { of to it.value } }.sortedBy { it.second.day }
    fold(TAKEN_ANCHOR, message("taken.heading"), if (rows.isEmpty()) message("taken.none") else message("taken.count", rows.size)) {
        if (rows.isNotEmpty()) dataTable(
            listOfNotNull(
                Column<Pair<Reached, TakenItem>>(message("product.column.item"), Kind.MAIN) { (of, one) ->
                    val item = taken.item(of, one)
                    span(MONO) { linked("${of.ref(one.item.number)}", item?.webUrl) }
                    +" ${item?.title ?: one.title}"
                },
                Column(message("taken.column.day"), Kind.TEXT) { (_, one) -> +one.said().replaceFirstChar(Char::uppercase) },
                if (writes) Column(message("productRelease.column.answer"), Kind.CONTROLS) { (_, one) -> giveBack(one, message("taken.giveBack")) } else null,
            ),
            rows, name = message("taken.heading"),
        )
        note { +message("taken.note") }
        if (writes) form(action = TAKEN_PAGE, method = FormMethod.post, classes = "controls") {
            label {
                +"${message("taken.field")} "
                input(type = InputType.text, name = "item") {
                    required = true
                    placeholder = names.first()?.let { "$it#12" } ?: "12"
                }
            }
            button(type = ButtonType.submit, name = "answer") {
                value = TAKE
                +message("taken.take")
            }
        }
    }
}
