package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.learning.OwnWriting
import com.skohscripts.hermes.core.links.RequestLink
import com.skohscripts.hermes.core.product.AnsweredPair
import com.skohscripts.hermes.core.product.Close
import com.skohscripts.hermes.core.product.ItemRef
import com.skohscripts.hermes.core.product.LinkPlace
import com.skohscripts.hermes.core.product.Said
import com.skohscripts.hermes.core.product.SimilarWork
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.core.writes
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.HttpStatusCode
import io.ktor.http.encodeURLParameter
import io.ktor.server.application.Application
import io.ktor.server.html.respondHtml
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.html.ButtonType
import kotlinx.html.FORM
import kotlinx.html.FlowContent
import kotlinx.html.FormMethod
import kotlinx.html.InputType
import kotlinx.html.a
import kotlinx.html.button
import kotlinx.html.div
import kotlinx.html.form
import kotlinx.html.hiddenInput
import kotlinx.html.input
import kotlinx.html.label
import kotlinx.html.option
import kotlinx.html.p
import kotlinx.html.select
import kotlinx.html.span
import java.time.LocalDate

/** The address of the search and of its answers (machine-learning § Interfaces). */
internal const val SIMILAR_PAGE = "/work-items/similar"

/** The pages that an answer comes back to, but for the search itself. */
internal const val FROM_ITEM = "item"
internal const val FROM_TRIAGE = "categorisation"

/** The older work item [ref] that has the same title as another (machine-learning R30), and whether a person [refused] it. */
internal class SameTitle(val ref: ItemRef, val item: WorkItem, val refused: Boolean)

/** The work items of a [product] as a person searches them (machine-learning R30), one tracker or several, learning on or off. */
internal class SimilarWorks(val product: List<Reached>, private val store: LocalStore, today: () -> LocalDate) {
    val trackers: List<Reached> = product.filter { it.isCompared }
    val links = ConfirmedLinks(product, store)
    private val texts = Drawn<SimilarWork>(trackers, store, today) { items, _, before -> SimilarWork(items, before, OwnWriting(product.map { it.profile })) }

    /** How many work items it leaves out. */
    val older: Int get() = texts.older

    suspend fun read(): SimilarWork? = texts.again()
    suspend fun now(): SimilarWork? = texts.now()

    /** The older one of the same title, by the later one; not of two that a person linked since. */
    suspend fun sameTitles(): Map<ItemRef, SameTitle> {
        val known = now() ?: return emptyMap()
        val said = withContext(Dispatchers.IO) { store.answersWithin(trackers) }.associate { it.pair to it.said }
        return known.sameTitles.filter { (one, other) -> said[setOf(one, other)].let { it == null || it == Said.REFUSED } }
            .mapValues { (one, other) -> SameTitle(other, known.items.getValue(other), refused = setOf(one, other) in said) }
    }
}

/** Whether the pages lead this viewer to the search, which a shared view does not open. */
internal fun Viewer?.searches(): Boolean = this?.shared != true && mayRead(SIMILAR_PAGE)

/** The search of similar work, and what a person says of two work items of one tracker (machine-learning R30, R31); [requests] are those of the page "Links". */
internal fun Application.similarWorkPage(similar: SimilarWorks, store: LocalStore, notice: Notice, requests: LinkStore, today: () -> LocalDate) {
    val (product, trackers) = similar.product to similar.trackers
    // Two clicks at once would both find the title.
    val answering = Mutex()

    /** Keeps the [answer] of a person on [one] and [other], two work items of the tracker [of], and writes the link that they ask for. What the notice says, `null` when it is about nothing that HERMES knows any more. */
    suspend fun answer(of: Reached, one: ItemRef, other: ItemRef, answer: String?): Told? {
        val given = store.answersWithin(trackers).firstOrNull { it.pair == setOf(one, other) }
        val named = "$one, $other"
        fun keep(said: Said, one: ItemRef, other: ItemRef) = store.answerProposals(listOf(AnsweredPair(of.address(one.number), of.address(other.number), said, "${today()}")))
        return when (answer) {
            "back" -> given?.takeIf { it.said == Said.REFUSED }?.let {
                it.forget(store)
                Told(message("sameWork.done.back", named))
            }
            "refuse" -> if (similar.sameTitles()[one]?.ref != other) null else {
                keep(Said.REFUSED, one, other)
                Told(if (of.tracker.writes) message("sameTitle.done", named, "$one") else message("sameTitle.done.row", named))
            }
            "link", "blocks", "blocked" -> {
                val said = if (answer == "link") Said.RELATED else Said.BLOCKS
                val (first, second) = if (answer == "blocked") other to one else one to other
                val cached = store.workItems(of.profile.deliveryTracker.apiUrl, of.profile.deliveryTracker.project, setOf(one.number, other.number))
                if (cached.size < 2 || LinkPlace.TRACKER !in similar.links.places(said, first, second)) return null
                val outcome = similar.links.write(said, first, second, LinkPlace.TRACKER)
                if (!outcome.held && !outcome.failed) keep(said, first, second)
                val text = message("sameWork.done.written", named, outcome.words)
                Told(if (outcome.held) message("held.notice", text) else text, outcome.failed)
            }
            else -> null
        }
    }

    routing {
        get(SIMILAR_PAGE) {
            if (trackers.isEmpty()) return@get call.respond(HttpStatusCode.NotFound)
            val shown = notice.take()
            val asked = call.request.queryParameters
            val names = trackers.mapNotNull { it.name }
            val kept = keptTrackers(asked.getAll("tracker").orEmpty(), names)
            // What a person types comes first: the page may already be about something else.
            val title = asked["title"].orEmpty().trim()
            val named = if (title.isEmpty()) asked["item"].orEmpty().trim() else ""
            val number = if (title.isEmpty() && named.isEmpty()) asked["request"].orEmpty().trim() else ""
            val request = if (number.isEmpty() || !call.viewer.mayRead("/links")) null else withContext(Dispatchers.IO) { requests.all() }.firstOrNull { "${it.request}" == number && it.subject.isNotEmpty() }
            val known = similar.now()
            val ref = ItemRef.parse(named)?.takeIf { known != null && it in known.items }
            fun among(one: ItemRef) = if (request == null) one.keptBy(kept) else one.tracker == product.linked.name
            val near = if (known == null) emptyList() else withContext(Dispatchers.Default) {
                ref?.let { known.closest(it, ::among) } ?: (request?.subject ?: title).takeIf { it.isNotEmpty() }?.let { known.closest(it, ::among) }.orEmpty()
            }
            val taking = call.taking(product, store)
            call.respondHtml {
                pageHead(message("similar.pageTitle"))
                page("/work-items", call.viewer, WIDE) {
                    pageTitle(message("similar.heading"), line = null) {
                        a(href = if (number.isEmpty()) "/work-items" else "/links", classes = LINK_BUTTON) { +message(if (number.isEmpty()) "edit.back" else "similar.links") }
                    }
                    lastNotice(shown)
                    form(action = SIMILAR_PAGE, method = FormMethod.get, classes = "filters") {
                        if (ref != null) hiddenInput(name = "item") { value = "$ref" }
                        label {
                            +"${message("similar.field")} "
                            input(type = InputType.text, name = "title") { value = title }
                        }
                        trackerFilter(names, kept)
                        button(type = ButtonType.submit) { +message("closest.find") }
                    }
                    leftOut(similar.older)
                    when {
                        title.isEmpty() && named.isEmpty() && number.isEmpty() -> return@page
                        known == null -> return@page empty(message("sameWork.comparing"))
                        named.isNotEmpty() && ref == null -> return@page empty(message(if (similar.older > 0) "closest.older" else "closest.unknown", named))
                        number.isNotEmpty() && request == null -> return@page empty(message("similar.noRequest", number))
                    }
                    if (ref != null) p { workItem(ref, known.items.getValue(ref)) }
                    if (request != null) p { +message("similar.request", number, request.subject) }
                    if (near.isEmpty()) return@page empty(message("similar.none"))
                    closeOnes(near, known, when {
                        request != null -> requestLink(request).takeIf { call.viewer.let { it == null || Permission.LINKS_WRITE in it.permissions } }
                        ref != null && call.writes -> itemLink(ref, near, similar)
                        else -> null
                    }, taking)
                    note { +message(if (ref == null) "similar.worth.title" else "similar.worth") }
                }
            }
        }
        post(SIMILAR_PAGE) {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val form = call.receiveParameters()
            val refs = form.getAll("item").orEmpty().mapNotNull(ItemRef::parse).distinct()
            val of = trackers.firstOrNull { one -> refs.size == 2 && refs.all { it.tracker == one.name } } ?: return@post call.respond(HttpStatusCode.NotFound)
            val told = answering.withLock { withContext(Dispatchers.IO) { answer(of, refs[0], refs[1], form["answer"]) } }
            if (told == null) notice.set(message("productRelease.answered"), failed = true) else notice.set(told.text, told.failed)
            call.seeOther(
                when (form["from"]) {
                    FROM_ITEM -> "${of.workItems}/${refs[0].number}/edit"
                    FROM_TRIAGE -> triageAddress(product, form["back"].orEmpty())
                    else -> similarAddress(refs[0])
                },
            )
        }
    }
}

private fun ItemRef.keptBy(names: List<String>) = names.isEmpty() || tracker in names

private fun similarAddress(ref: ItemRef) = "$SIMILAR_PAGE?item=${"$ref".encodeURLParameter()}"

private fun FlowContent.workItem(ref: ItemRef, item: WorkItem) {
    span(MONO) { linked("$ref", item.webUrl) }
    +" ${item.title}"
}

/** The work items [near] to what was asked, the closest first, each with what a person may [do][act] with it, [taking] it in "To do" included (work-queues R43). */
private fun FlowContent.closeOnes(near: List<Close>, known: SimilarWork, act: (FlowContent.(ItemRef) -> Unit)?, taking: Taking?) = dataTable(
    listOfNotNull(
        Column<Close>(message("product.column.item"), Kind.MAIN) { workItem(it.ref, known.items.getValue(it.ref)) },
        Column(message("backlog.column.state"), Kind.STATE) { stateChip(known.items.getValue(it.ref).state == WorkItemState.OPEN) },
        Column(message("backlog.column.milestone"), Kind.KEY, 2) { one -> known.items.getValue(one.ref).milestone?.let { +it } ?: absent() },
        Column(message("closest.column.words"), Kind.TEXT, 3) { +it.words.joinToString(", ") },
        if (act == null && near.none { taking?.offers(it.ref, known.items[it.ref]) == true }) null else Column(message("productRelease.column.answer"), Kind.CONTROLS) { one ->
            act?.invoke(this, one.ref)
            taking?.offer(this, one.ref, known.items[one.ref])
        },
    ),
    near, name = message("similar.table"), id = "similar-items",
)

/** "Link" beside each line of the search of a [request]: its work items and that one, as the page "Links" records them (links R5). */
private fun requestLink(request: RequestLink): FlowContent.(ItemRef) -> Unit = { line ->
    form(action = "/links/${request.request}", method = FormMethod.post) {
        hiddenInput(name = "workItems") { value = (request.workItems + line.number).distinct().joinToString(", ") }
        button(type = ButtonType.submit) {
            attributes["aria-label"] = message("similar.link.request", "$line", "${request.request}")
            +message("similar.link")
        }
    }
}

/** What a person may do with a line beside the work item [ref]: "Link" in its tracker, or the page of the two trackers; `null` when no line of these [near] ones has either. */
private fun itemLink(ref: ItemRef, near: List<Close>, similar: SimilarWorks): (FlowContent.(ItemRef) -> Unit)? {
    val several = compared(similar.product).map { it.name }
    fun links(line: ItemRef) = line.tracker == ref.tracker && similar.links.places(Said.RELATED, ref, line).isNotEmpty()
    fun says(line: ItemRef) = line.tracker != ref.tracker && ref.tracker in several && line.tracker in several
    if (near.none { links(it.ref) || says(it.ref) }) return null
    return { line ->
        if (links(line)) form(action = SIMILAR_PAGE, method = FormMethod.post, classes = "controls") {
            // The blockers of a work item stand in its form, which a request does not have (product R77).
            if (similar.links.follows(ref) && LinkPlace.TRACKER in similar.links.places(Said.BLOCKS, ref, line)) linkChoice(ref, line) else linkButton(ref, line)
        }
        if (says(line)) a(href = "$CLOSEST_PAGE?item=${"$ref".encodeURLParameter()}&with=${"$line".encodeURLParameter()}") {
            attributes["aria-label"] = message("similar.say.label", "$ref", "$line")
            +message("similar.say")
        }
    }
}

private fun FORM.linkButton(ref: ItemRef, other: ItemRef) {
    pair(ref, other)
    answer("link", message("similar.link"), message("similar.link.label", "$ref", "$other"))
}

/** What the request [ref] is for the [other] one, to choose, then "Link". */
private fun FORM.linkChoice(ref: ItemRef, other: ItemRef) {
    pair(ref, other)
    select {
        name = "answer"
        attributes["aria-label"] = "${message("sameWork.as")}${colon()}$ref, $other"
        for ((value, text) in listOf("link" to message("sameWork.as.related", "$ref", "$other"), "blocks" to message("sameWork.as.blocks", "$ref", "$other"), "blocked" to message("sameWork.as.blocks", "$other", "$ref"))) option {
            this.value = value
            +text
        }
    }
    button(type = ButtonType.submit) {
        attributes["aria-label"] = message("similar.link.label", "$ref", "$other")
        +message("similar.link")
    }
}

private fun FORM.pair(ref: ItemRef, other: ItemRef) = listOf(ref, other).forEach { hiddenInput(name = "item") { value = "$it" } }

private fun FORM.answer(answer: String, text: String, label: String) = button(type = ButtonType.submit, name = "answer") {
    attributes["aria-label"] = label
    value = answer
    +text
}

/** "Same title as #12" beside the work item [ref] (machine-learning R30); with [links], for who may write, the answers, which come back to the page they are [from], with its filters, [back]. */
internal fun FlowContent.sameTitle(ref: ItemRef, title: SameTitle, links: ConfirmedLinks?, from: String, back: String = "") = div("offered") {
    span(SUB) {
        naming(message(if (title.refused) "sameTitle.refused" else "sameTitle.said", HERE)) { span(MONO) { linked("${title.ref}", title.item.webUrl) } }
        if (!title.refused) {
            +" "
            stateChip(title.item.state == WorkItemState.OPEN)
        }
    }
    if (links != null) form(action = SIMILAR_PAGE, method = FormMethod.post, classes = "actions") {
        hiddenInput(name = "from") { value = from }
        hiddenInput(name = "back") { value = back }
        val both = "$ref" to "${title.ref}"
        if (title.refused) {
            pair(ref, title.ref)
            answer("back", message("productRelease.takeBack"), message("sameTitle.back.label", both.first, both.second))
        } else {
            if (links.places(Said.RELATED, ref, title.ref).isEmpty()) pair(ref, title.ref) else linkButton(ref, title.ref)
            answer("refuse", message("sameTitle.refuse"), message("sameTitle.refuse.label", both.first, both.second))
        }
    }
}

/** What the form of the work item [ref] says of similar work: the way to the search, and the older one of the same [title], with the answers when there are [links], for who may write. */
internal fun FlowContent.similarWork(ref: ItemRef, title: SameTitle?, links: ConfirmedLinks?) {
    p { a(href = similarAddress(ref)) { +message("similar.heading") } }
    if (title == null) return
    sameTitle(ref, title, links, FROM_ITEM)
    if (!title.refused) note { +message("sameTitle.worth") }
}
