package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.dependencies.BlockerStatus
import com.skohscripts.hermes.core.learning.Resemblance
import com.skohscripts.hermes.core.product.Alike
import com.skohscripts.hermes.core.product.AnsweredPair
import com.skohscripts.hermes.core.product.Close
import com.skohscripts.hermes.core.product.FarItem
import com.skohscripts.hermes.core.product.ItemAddress
import com.skohscripts.hermes.core.product.ItemRef
import com.skohscripts.hermes.core.product.Said
import com.skohscripts.hermes.core.product.SameWork
import com.skohscripts.hermes.core.product.TrackerLinks
import com.skohscripts.hermes.core.product.alike
import com.skohscripts.hermes.core.product.closest
import com.skohscripts.hermes.core.product.looksMoved
import com.skohscripts.hermes.core.product.ownTexts
import com.skohscripts.hermes.core.product.sameWork
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.server.html.respondHtml
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.FormMethod
import kotlinx.html.InputType
import kotlinx.html.a
import kotlinx.html.br
import kotlinx.html.button
import kotlinx.html.form
import kotlinx.html.h2
import kotlinx.html.hiddenInput
import kotlinx.html.id
import kotlinx.html.input
import kotlinx.html.label
import kotlinx.html.li
import kotlinx.html.option
import kotlinx.html.p
import kotlinx.html.select
import kotlinx.html.span
import kotlinx.html.ul
import java.time.LocalDate
import java.util.Locale

/** The addresses of the answers and of the closest work items (product § Interfaces). */
private const val SAME_WORK_PAGE = "/product/same-work"
private const val CLOSEST_PAGE = "/product/closest"

/** The place of the proposals on "Product". */
private const val PROPOSALS = "same-work"

/** A work item closed for longer proposes nothing by itself (product R21). */
private const val LIVE_DAYS = 30L

/** Up to how many work items a page compares the texts by itself, in a fraction of a second (product R21). */
private const val FEW = 1_000

/** How many proposals "Product" shows, how many labels are the closest to a subject, and over how many work items each (product R44, R28). */
private const val PROPOSALS_SHOWN = 20
private const val CLOSEST_LABELS = 5
private const val LABEL_ITEMS = 30

/** What the comparison of the texts of a product gave (product R21): the pairs [found] and, for the other questions, what is compared of each work item and by what. */
internal class Compared(val found: List<Alike>, val written: Map<ItemRef, String>, val resemblance: Resemblance)

/** A proposal as its row shows it: its [items], the first one opened first, and whether the first two [look moved][moved] from one tracker to the other. */
internal class Proposed(val work: SameWork, val items: List<Pair<ItemRef, WorkItem>>) {
    /** Which one of two was moved to the other, as they look: the closed one; `null` when they do not look so (product R23). */
    val moved: ItemRef? = items.takeIf { it.size == 2 && looksMoved(it[0].second, it[1].second) }?.let { two -> (two.firstOrNull { it.second.state == WorkItemState.CLOSED } ?: two[0]).first }
}

/** The work items of the [product] whose texts are compared, those of the trackers whose parts hold them and the links, kept in memory until the cache of [store] or the day changes (product R21). */
internal class SameWorks(private val product: List<Reached>, private val store: LocalStore, private val today: () -> LocalDate) {
    private val trackers = listed(product).takeIf { it.size > 1 }.orEmpty()

    /** Whether there is something to compare: never in a product of one tracker (product R2). */
    val compares: Boolean get() = trackers.isNotEmpty()

    private val computing = Mutex()
    private var seen: Pair<Long, LocalDate>? = null
    private var read: Pair<LocalDate, Int>? = null

    @Volatile
    private var last: Compared? = null

    /** Compares the texts again when a work item or the day has changed: an answer changes neither. */
    suspend fun compare(): Compared? = if (compares) computing.withLock { compared(Int.MAX_VALUE) } else null

    /** What is known now: a page waits for the comparison of a few work items only, the others being compared in the background; `null` before the first one. */
    suspend fun now(): Compared? {
        if (!compares || !computing.tryLock()) return last
        return try {
            compared(FEW)
        } finally {
            computing.unlock()
        }
    }

    private suspend fun compared(atMost: Int): Compared? {
        // Read before the cache: a change that comes in between is seen the next time.
        val asked = store.changes to today()
        if (asked == seen) return last
        val items = withContext(Dispatchers.IO) { trackers.flatMap { one -> store.workItemsOf(one).map { one.ref(it.number) to it } }.toMap() }
        val given = asked.second to items.hashCode()
        if (given != read) {
            if (items.size > atMost) return last
            last = withContext(Dispatchers.Default) {
                val since = "${asked.second.minusDays(LIVE_DAYS)}"
                val live = items.filterValues { it.state == WorkItemState.OPEN || it.closedAt.orEmpty().take(since.length) >= since }.keys
                // Their habits are those of each tracker: each is prepared on its own.
                val written = items.entries.groupBy({ it.key.tracker }) { it.toPair() }.values.map { all -> async { ownTexts(all.toMap()) } }.awaitAll().fold(emptyMap<ItemRef, String>()) { sum, one -> sum + one }
                val resemblance = Resemblance(written.values.asSequence())
                Compared(alike(items, live, written, resemblance), written, resemblance)
            }
            read = given
        }
        seen = asked
        return last
    }

    /** What HERMES proposes among the cached [items], tied by their [links], the closest first (product R21); `null` while it compares them for the first time. */
    suspend fun proposals(items: Map<Reached, List<WorkItem>>, links: Map<Reached, TrackerLinks>): List<Proposed>? {
        val compared = now() ?: return null
        val cached = items.flatMap { (one, all) -> all.map { one.ref(it.number) to it } }.toMap()
        val profiles = product.map { it.profile }
        val (answers, moved) = withContext(Dispatchers.IO) { store.answersOf(profiles) to product.associateWith { store.movedTo(it.profile, profiles) } }
        val tied = links.flatMap { (one, has) ->
            val several = has.blockers.map { (number, all) -> number to all.elsewhere } + has.mentions.toList() + has.parents.map { (number, parent) -> number to listOf(parent) }
            (several.flatMap { (number, others) -> others.map { number to it.ref } } + moved.getValue(one).toList()).mapNotNull { (number, other) -> other?.let { setOf(one.ref(number), it) } }
        }.toSet()
        // A work item that left since the comparison is proposed no more.
        return sameWork(compared.found.filter { it.one in cached && it.other in cached }, tied, answers.apart, answers.same).map { work ->
            Proposed(work, work.items.filter { it in cached }.map { it to cached.getValue(it) }.sortedWith(compareBy({ it.second.createdAt.orEmpty() }, { one -> trackers.indexOfFirst { it.name == one.first.tracker } })))
        }
    }

    /** The closest work items of each other tracker to that one (product R22), in the order of the profile; `null` while HERMES compares them for the first time. */
    suspend fun closest(ref: ItemRef): List<Close>? {
        val compared = now() ?: return null
        if (ref !in compared.written) return emptyList()
        val near = withContext(Dispatchers.Default) { closest(ref, compared.written, compared.resemblance) }
        return trackers.flatMap { near[it.name].orEmpty() }
    }

    /** The labels of the tracker [of], among [labelled], whose last work items have the closest words to those of the [subject] (product R28); none before the first comparison. */
    suspend fun closestLabels(subject: List<Pair<ItemRef, WorkItem>>, of: Reached, labelled: Map<String, List<WorkItem>>): List<String> {
        val compared = now() ?: return emptyList()
        fun words(items: List<Pair<ItemRef, WorkItem>>) =
            compared.resemblance.words(items.sortedByDescending { it.second.createdAt.orEmpty() }.take(LABEL_ITEMS).mapNotNull { compared.written[it.first] }.joinToString("\n"))
        return withContext(Dispatchers.Default) {
            val own = words(subject)
            labelled.map { (label, items) -> label to (own cosine words(items.map { of.ref(it.number) to it })) }.filter { it.second > 0 }.sortedByDescending { it.second }.take(CLOSEST_LABELS).map { it.first }
        }
    }
}

/** The answers to the proposals and the page of the closest work items (product R22, R23, R70), over the [trackers] of a product; none is there with one tracker (R2). */
internal fun Route.sameWorkPages(trackers: List<Reached>, store: LocalStore, notice: Notice, same: SameWorks, today: () -> LocalDate) {
    // Two clicks at once would both find the proposal.
    val answering = Mutex()
    val profiles = trackers.map { it.profile }

    /** Keeps what the [form] says of a proposal, or takes an answer back; the sentence of the notice, `null` when it is about nothing that is proposed or answered any more. */
    suspend fun answer(form: Parameters): String? {
        val refs = form.getAll("item").orEmpty().mapNotNull(ItemRef::parse).distinct()
        val answers = store.answersOf(profiles)
        if (form["answer"] == "back") {
            val answer = answers.firstOrNull { it.pair == refs.toSet() } ?: return null
            answer.forget(store)
            return "back"
        }
        val items = trackers.associateWith { store.workItemsOf(it) }
        val proposed = same.proposals(items, store.linksOf(trackers, items)).orEmpty()
        if (refs.size < 2 || proposed.none { it.work.items.containsAll(refs) }) return null
        val what = if (form["answer"] == "refuse") "refused" else form["as"]
        // Several are the same work or are not: what else two may be is asked of two.
        val (said, turned) = when (what) {
            "refused" -> Said.REFUSED to false
            "same" -> Said.SAME_WORK to false
            "moved", "moved-back" -> Said.MOVED to (what == "moved-back")
            "related" -> Said.RELATED to false
            "blocks", "blocked" -> Said.BLOCKS to (what == "blocked")
            else -> return null
        }
        if (refs.size > 2 && said != Said.REFUSED && said != Said.SAME_WORK) return null
        fun address(ref: ItemRef) = trackers.first { it.name == ref.tracker }.profile.deliveryTracker.let { ItemAddress(it.apiUrl, it.project, ref.number) }
        val answered = answers.map { it.pair }.toSet()
        val pairs = refs.flatMapIndexed { place, one -> refs.drop(place + 1).map { one to it } }.filter { (one, other) -> setOf(one, other) !in answered }
        store.answerProposals(pairs.map { (one, other) -> AnsweredPair(address(if (turned) other else one), address(if (turned) one else other), said, "${today()}") })
        return if (said == Said.REFUSED) "refused" else "kept"
    }

    post(SAME_WORK_PAGE) {
        if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
        if (trackers.size < 2) return@post call.respond(HttpStatusCode.NotFound)
        val form = call.receiveParameters()
        val done = answering.withLock { withContext(Dispatchers.IO) { answer(form) } }
        if (done == null) notice.set(message("productRelease.answered"), failed = true)
        else notice.set(message("sameWork.done.$done", form.getAll("item").orEmpty().joinToString(", ")))
        call.seeOther("/product#$PROPOSALS")
    }

    get(CLOSEST_PAGE) {
        if (trackers.size < 2) return@get call.respond(HttpStatusCode.NotFound)
        val asked = call.request.queryParameters["item"].orEmpty().trim()
        val ref = ItemRef.parse(asked)
        val cached = withContext(Dispatchers.IO) { trackers.flatMap { one -> store.workItemsOf(one).map { one.ref(it.number) to it } }.toMap() }
        val item = cached[ref]?.takeIf { listed(trackers).any { one -> one.name == ref!!.tracker } }
        val near = item?.let { same.closest(ref!!) }
        call.respondHtml {
            pageHead(message("closest.pageTitle"))
            page("/product", call.viewer, WIDE) {
                pageTitle(message("closest.heading"), line = null) { a(href = "/product", classes = LINK_BUTTON) { +message("closest.back") } }
                closestForm(asked)
                when {
                    asked.isEmpty() -> return@page
                    item == null -> empty(message("closest.unknown", asked))
                    near == null -> empty(message("sameWork.comparing"))
                    near.isEmpty() -> empty(message("closest.none", asked))
                    else -> closestTable(ref!!, item, near, cached)
                }
            }
        }
    }
}

private fun closenessText(value: Double) = "%.2f".format(Locale.ROOT, value)

private fun far(ref: ItemRef, item: WorkItem) = FarItem(item.webUrl, item.title, if (item.state == WorkItemState.CLOSED) BlockerStatus.CLOSED else BlockerStatus.OPEN, ref)

/** The link from the form of a work item to those that are the closest to it (product R22). */
internal fun FlowContent.closestLink(ref: ItemRef) = p { a(href = "$CLOSEST_PAGE?item=${"$ref".replace("#", "%23")}") { +message("closest.heading") } }

/** The field that asks for the closest work items to one (product R22). */
private fun FlowContent.closestForm(asked: String, example: String = "") = form(action = CLOSEST_PAGE, method = FormMethod.get, classes = "controls") {
    id = "closest"
    label {
        +"${message("closest.field")} "
        input(type = InputType.text, name = "item") {
            value = asked
            required = true
            placeholder = example
        }
    }
    button(type = ButtonType.submit) { +message("closest.find") }
}

private fun FlowContent.closestTable(ref: ItemRef, item: WorkItem, near: List<Close>, cached: Map<ItemRef, WorkItem>) {
    p { far(far(ref, item), titled = true) }
    val columns = listOf(
        Column<Close>(message("product.column.item"), Kind.MAIN) { far(far(it.ref, cached.getValue(it.ref)), titled = true) },
        Column(message("closest.column.words"), Kind.TEXT, 2) { +it.words.joinToString(", ") },
        Column(message("closest.column.closeness"), Kind.NUMBER) { +closenessText(it.closeness) },
    )
    dataTable(columns, near.filter { it.ref in cached }, name = message("closest.heading"), id = "closest-items")
    note { +message("closest.note") }
}

/** What "Product" shows of the same work in several trackers (product R44): the [proposals], `null` while HERMES compares the texts, the field of R22, and the [answers] given, with the forms to who [writes]. */
internal fun FlowContent.sameWorks(proposals: List<Proposed>?, answers: List<Answer>, items: Map<Reached, List<WorkItem>>, writes: Boolean) {
    if (proposals.isNullOrEmpty()) {
        h2 { +message("sameWork.table") }
        empty(message(if (proposals == null) "sameWork.comparing" else "sameWork.none"), id = PROPOSALS)
    } else {
        proposalTable(proposals, writes)
    }
    closestForm("", example = items.entries.firstOrNull { it.value.isNotEmpty() }?.let { (one, all) -> "${one.ref(all.first().number)}" }.orEmpty())
    if (answers.isEmpty()) return
    val cached = items.flatMap { (one, all) -> all.map { one.ref(it.number) to it } }.toMap()
    fold("same-work-answers", message("sameWork.answers", answers.size), message("sameWork.answers.holds")) {
        ul {
            for (answer in answers.asReversed()) li {
                for (ref in listOf(answer.one, answer.other)) {
                    if (ref == answer.other) +" ${message("sameWork.said.${answer.said}")} "
                    val item = cached[ref]
                    // One that was moved is no longer where it was, and nothing is wrong.
                    if (item != null) far(far(ref, item), titled = true) else span(MONO) { +"$ref" }
                    if (item == null && answer.said != Said.MOVED) +" ${message("sameWork.unreadable")}"
                }
                +" · ${answer.day} "
                if (writes) form(action = SAME_WORK_PAGE, method = FormMethod.post) {
                    for (ref in listOf(answer.one, answer.other)) hiddenInput(name = "item") { value = "$ref" }
                    answerButton("back", message("productRelease.takeBack"), listOf(answer.one, answer.other))
                }
            }
        }
    }
}

private fun FlowContent.answerButton(value: String, text: String, refs: List<ItemRef>) = button(type = ButtonType.submit, name = "answer") {
    this.value = value
    attributes["aria-label"] = "$text${colon()}${refs.joinToString(", ")}"
    +text
}

private fun FlowContent.proposalTable(proposals: List<Proposed>, writes: Boolean) {
    val shown = proposals.take(PROPOSALS_SHOWN)
    val rows = shown.withIndex().associate { (index, one) -> one to "$PROPOSALS-${index + 1}" }
    val columns = listOfNotNull(
        Column<Proposed>(message("sameWork.column.items"), Kind.MAIN) { one ->
            one.items.forEachIndexed { index, (ref, item) ->
                if (index > 0) br
                if (writes && one.items.size > 2) input(type = InputType.checkBox, name = "item") {
                    value = "$ref"
                    checked = true
                    attributes["form"] = rows.getValue(one)
                    attributes["aria-label"] = message("bulk.select", "$ref")
                }
                far(far(ref, item), titled = true)
            }
        },
        Column(message("sameWork.column.why"), Kind.TEXT, 2) { +message(if (it.work.sameTitle) "sameWork.why.title" else "sameWork.why.texts", closenessText(it.work.closeness)) },
        Column<Proposed>(message("productRelease.column.answer"), Kind.CONTROLS) { answerForm(it, rows.getValue(it)) }.takeIf { writes },
    )
    dataTable(columns, shown, caption = message("sameWork.table"), id = PROPOSALS)
    note { +listOfNotNull(message("sameWork.more", proposals.size, shown.size).takeIf { proposals.size > shown.size }, message("sameWork.note")).joinToString(" ") }
}

/** The answer to a proposal (product R23): what the two work items are, or, of three or more, whether those ticked are the same work. */
private fun FlowContent.answerForm(one: Proposed, name: String) = form(action = SAME_WORK_PAGE, method = FormMethod.post, classes = "controls") {
    id = name
    val refs = one.items.map { it.first }
    if (refs.size > 2) {
        hiddenInput(name = "as") { value = "same" }
        answerButton("confirm", message("sameWork.same"), refs)
    } else {
        for (ref in refs) hiddenInput(name = "item") { value = "$ref" }
        val (first, second) = refs
        val chosen = if (one.moved == null) "same" else if (one.moved == first) "moved" else "moved-back"
        val choices = listOf(
            "same" to message("sameWork.as.same"), "moved" to message("sameWork.as.moved", "$first", "$second"), "moved-back" to message("sameWork.as.moved", "$second", "$first"),
            "related" to message("sameWork.as.related"), "blocks" to message("sameWork.as.blocks", "$first", "$second"), "blocked" to message("sameWork.as.blocks", "$second", "$first"),
        )
        select {
            this.name = "as"
            attributes["aria-label"] = "${message("sameWork.as")}${colon()}${refs.joinToString(", ")}"
            for ((value, text) in choices) option {
                this.value = value
                if (value == chosen) selected = true
                +text
            }
        }
        answerButton("confirm", message("sameWork.confirm"), refs)
    }
    answerButton("refuse", message("sameWork.refuse"), refs)
}
