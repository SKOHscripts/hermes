package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.learning.OwnWriting
import com.skohscripts.hermes.core.links.RequestLink
import com.skohscripts.hermes.core.product.AnsweredPair
import com.skohscripts.hermes.core.product.Close
import com.skohscripts.hermes.core.product.ItemRef
import com.skohscripts.hermes.core.product.LinkPlace
import com.skohscripts.hermes.core.product.SIMILAR_ACROSS
import com.skohscripts.hermes.core.product.SIMILAR_LISTED
import com.skohscripts.hermes.core.product.Said
import com.skohscripts.hermes.core.product.SimilarWork
import com.skohscripts.hermes.core.product.TimeTaken
import com.skohscripts.hermes.core.product.daysTaken
import com.skohscripts.hermes.core.product.timeTaken
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.core.writes
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.encodeURLParameter
import io.ktor.http.formUrlEncode
import io.ktor.http.parametersOf
import io.ktor.http.parseQueryString
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.html.respondHtml
import io.ktor.server.request.queryString
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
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

/** The pages that an answer comes back to. */
internal const val FROM_ITEM = "item"
internal const val FROM_TRIAGE = "categorisation"
internal const val FROM_SEARCH = "similar"

/** What the address of the search may ask for. */
private val ASKED = listOf("title", "item", "request", "tracker", "state")

/** The older work item [ref] that has the same title as another (machine-learning R30), and whether a person [refused] it. */
internal class SameTitle(val ref: ItemRef, val item: WorkItem, val refused: Boolean)

/** The work items of a [product] as a person searches them (machine-learning R30), one tracker or several, learning on or off. */
internal class SimilarWorks(val product: List<Reached>, private val store: LocalStore, today: () -> LocalDate) {
    val trackers: List<Reached> = product.filter { it.isCompared }
    val links = ConfirmedLinks(product, store)
    private val texts = Drawn<SimilarWork>(trackers, store, today, searchedAtMost()) { items, _, before -> SimilarWork(items, before, OwnWriting(product.map { it.profile })) { ensureActive() } }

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
            val state = WorkItemState.entries.firstOrNull { it.word() == asked["state"] }
            val known = similar.now()
            fun find(name: String) = ItemRef.parse(name)?.takeIf { known != null && it in known.items }
            // What a person types comes first: the page may already be about something else. It may be the name of a work item, "desk#12".
            val typed = asked["title"].orEmpty().trim()
            val byName = typed.takeIf { '#' in it }?.let(::find)
            val title = if (byName == null) typed else ""
            val named = byName?.toString() ?: if (title.isEmpty()) asked["item"].orEmpty().trim() else ""
            val number = if (title.isEmpty() && named.isEmpty()) asked["request"].orEmpty().trim() else ""
            val request = if (number.isEmpty() || !call.viewer.mayRead("/links")) null else withContext(Dispatchers.IO) { requests.all() }.firstOrNull { "${it.request}" == number && it.subject.isNotEmpty() }
            // Of a request that HERMES reads whole, the whole text is known.
            val ref = find(named) ?: request?.let { product.whole()?.ref(it.request) }?.takeIf { known != null && it in known.items }
            val from = trackers.firstOrNull { ref != null && it.name == ref.tracker }
            // The links name the work items of their tracker alone (links R5).
            val searched = if (request != null && ref == null) trackers.filter { it === product.linked } else trackers.filter { kept.isEmpty() || it.name in kept }
            // The requests are the other side of the work of a team, and this work that of a request.
            fun across(one: Reached) = one !== from && one.follows != (from?.follows == true)
            val lists = if (known == null) emptyList() else withContext(Dispatchers.Default) {
                val text = request?.subject ?: title
                fun among(item: WorkItem) = state == null || item.state == state
                searched.sortedBy { if (across(it)) 0 else if (it === from) 1 else 2 }.map { one ->
                    val count = if (across(one)) SIMILAR_ACROSS else SIMILAR_LISTED
                    val near = if (ref != null) known.closestIn(one.name, ref, count, ::among) else if (text.isEmpty()) emptyList() else known.closestIn(one.name, text, count, ::among)
                    CloseList(one, near.map { it to known.items.getValue(it.ref) }, timeTaken(one.counted(near.map { known.items.getValue(it.ref) })))
                }
            }
            val offers = Offers(ref, request, similar, call, withContext(Dispatchers.IO) { ref?.let { store.tiedTo(it, product) } ?: Ties() })
            val taking = call.taking(product, store)
            call.respondHtml {
                pageHead(message("similar.pageTitle"))
                page("/work-items", call.viewer, WIDE) {
                    pageTitle(message("similar.heading"), line = null) {
                        a(href = if (number.isEmpty()) "/work-items" else "/links", classes = LINK_BUTTON) { +message(if (number.isEmpty()) "edit.back" else "similar.links") }
                    }
                    lastNotice(shown)
                    form(action = SIMILAR_PAGE, method = FormMethod.get, classes = "filters") {
                        if (request != null) hiddenInput(name = "request") { value = number } else if (ref != null) hiddenInput(name = "item") { value = "$ref" }
                        label {
                            +"${message("similar.field")} "
                            input(type = InputType.text, name = "title") { value = title }
                        }
                        if (request == null || ref != null) trackerFilter(names, kept)
                        label {
                            +"${message("filter.state")} "
                            select {
                                name = "state"
                                for (one in listOf(null) + WorkItemState.entries) option {
                                    value = one?.word().orEmpty()
                                    if (one == state) selected = true
                                    +message("filter.state.${one?.word() ?: "all"}")
                                }
                            }
                        }
                        button(type = ButtonType.submit) { +message("closest.find") }
                    }
                    leftOut(similar.older, searchedAtMost())
                    when {
                        title.isEmpty() && named.isEmpty() && number.isEmpty() -> return@page
                        known == null -> return@page empty(message("sameWork.comparing"))
                        named.isNotEmpty() && ref == null -> return@page empty(message(if (similar.older > 0) "closest.older" else "closest.unknown", named))
                        number.isNotEmpty() && request == null -> return@page empty(message("similar.noRequest", number))
                    }
                    if (request != null) p { +message("similar.request", number, request.subject) } else if (ref != null) p { workItem(ref, known.items.getValue(ref)) }
                    if (lists.all { it.near.isEmpty() }) return@page empty(message("similar.none"))
                    lists.forEachIndexed { place, one -> closeOnes(one, offers, taking, several = names.isNotEmpty(), id = "similar-items".takeIf { place == 0 }) }
                    val worth = when {
                        // What was measured is a list of the open ones and of the closed ones.
                        state != null -> null
                        ref == null -> "similar.worth.title"
                        lists.any { it.of.follows && across(it.of) } -> "similar.worth.elsewhere"
                        from in searched -> "similar.worth"
                        else -> null
                    }
                    listOfNotNull(worth, "closest.note".takeIf { names.isNotEmpty() }).takeIf { it.isNotEmpty() }?.let { note { +it.joinToString(" ") { key -> message(key) } } }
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
                    else -> form["back"]?.let { similarAddress(parseQueryString(it)) } ?: similarAddress(refs[0])
                },
            )
        }
    }
}

/** Whether HERMES reads the requests of this tracker whole (product R77). */
private val Reached.follows: Boolean get() = profile.deliveryTracker.followed

/** The tracker of the requests that the page "Links" names, when HERMES reads them whole. */
private fun List<Reached>.whole(): Reached? = firstOrNull { it.follows && it.profile.deliveryTracker.apiUrl == linked.profile.requestTracker?.apiUrl }

/** The address of the search that this [query] asks for: what it knows, and nothing else. */
internal fun similarAddress(query: Parameters): String = Parameters.build {
    for (name in ASKED) appendAll(name, query.getAll(name).orEmpty().filter(String::isNotEmpty))
}.formUrlEncode().let { if (it.isEmpty()) SIMILAR_PAGE else "$SIMILAR_PAGE?$it" }

internal fun similarAddress(ref: ItemRef) = similarAddress(parametersOf("item", "$ref"))

private fun FlowContent.workItem(ref: ItemRef, item: WorkItem) {
    span(MONO) { linked("$ref", item.webUrl) }
    +" ${item.title}"
}

/** The work items of one tracker that are the closest to what was asked, the closest first, and how long most of the closed ones [took]. */
private class CloseList(val of: Reached, val near: List<Pair<Close, WorkItem>>, val took: TimeTaken?)

/** The work items that are [linked] to one already, and those that a person said to be something [else][apart]. */
private class Ties(val linked: Set<ItemRef> = emptySet(), val apart: Set<ItemRef> = emptySet())

/** What the trackers, the page "Links" and the answers of a person tie to [ref] in the [product]. */
private fun LocalStore.tiedTo(ref: ItemRef, product: List<Reached>): Ties {
    val profiles = product.map { it.profile }
    fun Iterable<Pair<ItemRef, ItemRef>>.other() = mapNotNull { (one, other) -> if (one == ref) other else one.takeIf { other == ref } }.toSet()
    val (apart, said) = (answersOf(profiles) + answersWithin(product)).partition { it.said == Said.REFUSED }.let { (no, yes) -> no.map { it.one to it.other }.other() to yes.map { it.one to it.other }.other() }
    return Ties(keptTies(profiles).map { it.first to it.third }.other() + recordedPairs(profiles).other() + said, apart)
}

/** What a person may do with a line of the search beside the work item [ref] or the [request] of the page "Links", and what is [tied] already; nothing beside a title. */
private class Offers(private val ref: ItemRef?, private val request: RequestLink?, private val similar: SimilarWorks, call: ApplicationCall, private val tied: Ties) {
    private val several = compared(similar.product).map { it.name }
    private val writes = call.writes
    private val records = call.viewer.let { it == null || Permission.LINKS_WRITE in it.permissions }
    private val back = call.request.queryString()

    /** Whether the page "Links" records that line: it asks for its own tracker alone. */
    private fun recorded(line: ItemRef) = request != null && line.tracker == similar.product.linked.name

    private fun linked(line: ItemRef) = if (recorded(line)) line.number in request!!.workItems else line in tied.linked

    private fun others(line: ItemRef) = ref != null && line.tracker != ref.tracker && ref.tracker in several && line.tracker in several

    /** Whether "Link" keeps, and writes where it may, what the page of the same work in several trackers does. */
    private fun confirms(line: ItemRef) = writes && !linked(line) && !recorded(line) && others(line) && line !in tied.apart

    /** Which of the two is said to be related to the other, and where that is written. */
    private fun related(line: ItemRef) = similar.links.related(ref!!, line).first().let { it to similar.links.places(Said.RELATED, it.first, it.second).firstOrNull() }

    /** Where "Link" writes beside these [lines], all of one tracker; `null` when none has it. */
    fun where(lines: List<ItemRef>): String? = lines.firstOrNull(::confirms)?.let { line ->
        val (said, place) = related(line)
        when (place) {
            null -> message("similar.where.HERMES")
            LinkPlace.TRACKER -> message("similar.where.TRACKER", placeName(place, said.first, said.second))
            LinkPlace.DESCRIPTION -> message("similar.where.DESCRIPTION", said.second.tracker.orEmpty())
        }
    }

    fun of(line: ItemRef): List<FlowContent.() -> Unit> = buildList {
        if (linked(line)) add { span(SECONDARY) { +message("similar.linked") } }
        else if (recorded(line)) { if (records) add { record(line) } }
        else if (confirms(line)) add { confirm(line) }
        else if (writes && ref != null && line.tracker == ref.tracker && similar.links.places(Said.RELATED, ref, line).isNotEmpty()) add { link(ref, line) }
        if (writes && others(line)) add {
            a(href = "$CLOSEST_PAGE?item=${"$ref".encodeURLParameter()}&with=${"$line".encodeURLParameter()}") {
                attributes["aria-label"] = message("similar.say.label", "$ref", "$line")
                +message("similar.say")
            }
        }
    }

    /** The work items of the request and that one, as the page "Links" records them (links R5). */
    private fun FlowContent.record(line: ItemRef) = form(action = "/links/${request!!.request}", method = FormMethod.post) {
        hiddenInput(name = "workItems") { value = (request.workItems + line.number).distinct().joinToString(", ") }
        button(type = ButtonType.submit) {
            attributes["aria-label"] = message("similar.link.request", "$line", "${request.request}")
            +message("similar.link")
        }
    }

    private fun FlowContent.confirm(line: ItemRef) = form(action = SAME_WORK_PAGE, method = FormMethod.post) {
        val (said, place) = related(line)
        pair(ref!!, line)
        hiddenInput(name = "by") { value = "hand" }
        hiddenInput(name = "as") { value = listOfNotNull(if (said.first == ref) "related" else "related-back", place?.name?.lowercase()).joinToString(" ") }
        hiddenInput(name = "from") { value = FROM_SEARCH }
        hiddenInput(name = "back") { value = back }
        answer("confirm", message("similar.link"), message("similar.link.label", "$ref", "$line"))
    }

    private fun FlowContent.link(ref: ItemRef, line: ItemRef) = form(action = SIMILAR_PAGE, method = FormMethod.post, classes = "controls") {
        hiddenInput(name = "back") { value = back }
        // The blockers of a work item stand in its form, which a request does not have (product R77).
        if (similar.links.follows(ref) && LinkPlace.TRACKER in similar.links.places(Said.BLOCKS, ref, line)) linkChoice(ref, line) else linkButton(ref, line)
    }
}

/** One [list] of the search, with what a person may do with a line, [taking] it in "To do" included (work-queues R43); the tracker names it when there are [several]. */
private fun FlowContent.closeOnes(list: CloseList, offers: Offers, taking: Taking?, several: Boolean, id: String?) {
    val name = if (several) message("similar.table.of", list.of.name.orEmpty()) else message("similar.table")
    val rows = list.near
    if (rows.isEmpty()) return empty(message("similar.none.of", list.of.name.orEmpty()), id)
    val acts = rows.associate { (line) -> line.ref to offers.of(line.ref) }
    val closed = rows.any { it.second.state == WorkItemState.CLOSED }
    dataTable(
        listOfNotNull(
            Column<Pair<Close, WorkItem>>(message("product.column.item"), Kind.MAIN) { (line, item) -> workItem(line.ref, item) },
            Column(message("backlog.column.state"), Kind.STATE) { (_, item) -> stateChip(item.state == WorkItemState.OPEN) },
            Column(message("backlog.column.milestone"), Kind.KEY, 2) { (_, item) -> item.milestone?.let { +it } ?: absent() },
            Column<Pair<Close, WorkItem>>(message("similar.column.closed"), Kind.DATE, 3) { (_, item) -> item.closedAt?.let { span(MONO) { +it.take(10) } } ?: absent() }.takeIf { closed },
            Column<Pair<Close, WorkItem>>(message("similar.column.took"), Kind.TEXT, 4) { (_, item) -> daysTaken(item)?.let { +message("similar.took", it.toInt()) } ?: absent() }.takeIf { closed },
            Column(message("closest.column.words"), Kind.TEXT, 5) { (line) -> +line.words.joinToString(", ") },
            if (acts.values.all { it.isEmpty() } && rows.none { (line, item) -> taking?.offers(line.ref, item) == true }) null else Column(message("productRelease.column.answer"), Kind.CONTROLS) { (line, item) ->
                acts.getValue(line.ref).forEach { it(); +" " }
                taking?.offer(this, line.ref, item)
            },
        ),
        rows, caption = name.takeIf { several }, name = name, id = id,
    )
    val took = list.took?.let { message("similar.taken.${it.unit}", it.count, it.of, it.from, it.to) }
    listOfNotNull(took, offers.where(rows.map { it.first.ref })).takeIf { it.isNotEmpty() }?.let { note { +it.joinToString(" ") } }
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
