package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.dependencies.BlockerStatus
import com.skohscripts.hermes.core.learning.OwnWriting
import com.skohscripts.hermes.core.learning.Resemblance
import com.skohscripts.hermes.core.product.Alike
import com.skohscripts.hermes.core.product.AnsweredPair
import com.skohscripts.hermes.core.product.Close
import com.skohscripts.hermes.core.product.FarItem
import com.skohscripts.hermes.core.product.ItemRef
import com.skohscripts.hermes.core.product.LinkPlace
import com.skohscripts.hermes.core.product.Said
import com.skohscripts.hermes.core.product.SameWork
import com.skohscripts.hermes.core.product.TrackerLinks
import com.skohscripts.hermes.core.product.alike
import com.skohscripts.hermes.core.product.closest
import com.skohscripts.hermes.core.product.looksMoved
import com.skohscripts.hermes.core.product.ownTexts
import com.skohscripts.hermes.core.product.sameWork
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.parseQueryString
import io.ktor.server.html.respondHtml
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.html.ButtonType
import kotlinx.html.FORM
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

/** The addresses of the answers and of the closest work items (product § Interfaces). */
internal const val SAME_WORK_PAGE = "/product/same-work"
internal const val CLOSEST_PAGE = "/product/closest"

/** The place of the proposals on "Product". */
private const val PROPOSALS = "same-work"

/** A work item closed for longer proposes nothing by itself (product R21). */
private const val LIVE_DAYS = 30L

/** Up to how many work items a page compares the texts by itself, in a fraction of a second (product R21). */
internal const val FEW = 1_000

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

/** The texts that HERMES compares at most: their closeness takes seconds for each ten thousand (product R77). */
internal const val COMPARED_AT_MOST = 10_000

/** The texts that the search of similar work reads at most: it asks for the closeness of one text at a time, and holds them all, so fewer with little [memory] (product R77). */
internal fun searchedAtMost(memory: Long = Runtime.getRuntime().maxMemory()): Int = requestsHeld(memory).coerceIn(COMPARED_AT_MOST, 50_000)

/** Of these lists, [most] work items at most: the small ones whole, then a part of each of the others, their open work items first, then the last closed. */
internal fun List<List<WorkItem>>.latest(most: Int = COMPARED_AT_MOST): List<List<WorkItem>> {
    var left = most
    val shares = IntArray(size)
    indices.sortedBy { this[it].size }.forEachIndexed { done, at ->
        shares[at] = minOf(this[at].size, left / (size - done))
        left -= shares[at]
    }
    return mapIndexed { at, items -> if (shares[at] == items.size) items else items.sortedWith(compareBy<WorkItem> { it.state != WorkItemState.OPEN }.thenByDescending { it.closedAt }).take(shares[at]) }
}

/** That HERMES does not compare the [older] work items of a page of close ones, over [most] of them; nothing when it compares them all. */
internal fun FlowContent.leftOut(older: Int, most: Int = COMPARED_AT_MOST) {
    if (older > 0) note { +message("closest.leftOut", most, older) }
}

/** What [draw] makes of the cached work items of the [trackers], [most] of them, kept in memory until the cache of [store] or the day changes (product R21, machine-learning R30), from what it made of them before. */
internal class Drawn<T : Any>(
    private val trackers: List<Reached>, private val store: LocalStore, private val today: () -> LocalDate, private val most: Int = COMPARED_AT_MOST, private val draw: suspend CoroutineScope.(Map<ItemRef, WorkItem>, LocalDate, T?) -> T,
) {
    private val drawing = Mutex()
    private var seen: Pair<Long, LocalDate>? = null
    private var read: Pair<LocalDate, Int>? = null
    private var size = 0

    /** How many work items were left out, the closed ones of longest ago. */
    @Volatile
    var older = 0
        private set

    @Volatile
    private var last: T? = null

    /** How many of the trackers had been read when [last] was drawn. */
    @Volatile
    private var over = 0
    private suspend fun trackersRead() = withContext(Dispatchers.IO) { trackers.count { one -> one.profile.deliveryTracker.let { store.refreshedAt(it.apiUrl, it.project) } != null } }

    /** Draws again when a work item or the day has changed: an answer changes neither. */
    suspend fun again(): T? = drawing.withLock { drawn(Int.MAX_VALUE) }

    /**
     * What is known now: a page waits for a few work items only, the others being drawn in the background; `null` before the first time, and once a tracker
     * was read for the first time since, of which it would say that nothing there is close.
     */
    suspend fun now(): T? {
        val known = if (!drawing.tryLock()) last else try {
            drawn(FEW)
        } finally {
            drawing.unlock()
        }
        return known?.takeIf { trackersRead() <= over }
    }

    private suspend fun drawn(atMost: Int): T? {
        // Read before the cache: a change that comes in between is seen the next time.
        val asked = store.changes to today()
        // Many are not even read by a page: their number is that of the last reading.
        if (asked == seen || size > atMost) return last
        val trackersRead = trackersRead()
        val items = withContext(Dispatchers.IO) { trackers.map(store::cachedItems).let { all -> older = all.sumOf { it.size }; all.latest(most).also { kept -> older -= kept.sumOf { it.size } } }.flatMapIndexed { at, all -> all.map { trackers[at].ref(it.number) to it } }.toMap() }
        size = items.size
        val given = asked.second to items.hashCode()
        if (given != read) {
            if (items.size > atMost) return last
            last = withContext(Dispatchers.Default) { draw(items, asked.second, last) }
            read = given
        }
        over = trackersRead
        seen = asked
        return last
    }
}

/** Those whose work items may be the same work as one of another (product R21): those that take part in the links, whatever their other parts. */
internal fun compared(trackers: List<Reached>) = trackers.filter { Part.LINKS in it.profile.deliveryTracker.parts }

/** The work items of the [product] whose texts are compared (product R21). */
internal class SameWorks(private val product: List<Reached>, private val store: LocalStore, today: () -> LocalDate) {
    private val trackers = compared(product).takeIf { it.size > 1 }.orEmpty()

    /** Whether there is something to compare: never in a product of one tracker (product R2). */
    val compares: Boolean get() = trackers.isNotEmpty()

    private val texts = Drawn<Compared>(trackers, store, today) { items, day, _ ->
        val since = "${day.minusDays(LIVE_DAYS)}"
        val wrote = OwnWriting(product.map { it.profile })
        val live = items.filterValues { it.state == WorkItemState.OPEN || it.closedAt.orEmpty().take(since.length) >= since }.keys
        // Their habits are those of each tracker: each is prepared on its own.
        val written = items.entries.groupBy({ it.key.tracker }) { it.toPair() }.values.map { all -> async { ownTexts(all.toMap(), wrote) } }.awaitAll().fold(emptyMap<ItemRef, String>()) { sum, one -> sum + one }
        val resemblance = Resemblance(written.values.asSequence())
        Compared(alike(items, live, written, resemblance), written, resemblance)
    }

    /** How many work items it leaves out. */
    val older: Int get() = texts.older

    /** Compares the texts again when a work item or the day has changed. */
    suspend fun compare(): Compared? = if (compares) texts.again() else null

    /** What is known now, `null` before the first comparison. */
    suspend fun now(): Compared? = if (compares) texts.now() else null

    /** Those that look like one of another tracker: what a page reads of a tracker whose work items it does not list. */
    suspend fun found(): Set<ItemRef> = now()?.found.orEmpty().flatMap { listOf(it.one, it.other) }.toSet()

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

    /** The closest work items of each other tracker to that one (product R22), in the order of the profile, after the one that a person [named], however far (product R72); `null` while HERMES compares them for the first time. */
    suspend fun closest(ref: ItemRef, named: ItemRef? = null): List<Close>? {
        val compared = now() ?: return null
        if (ref !in compared.written) return emptyList()
        return withContext(Dispatchers.Default) {
            fun among(written: Map<ItemRef, String>) = closest(ref, written, compared.resemblance)
            val near = among(compared.written)
            val asked = named?.let { among(compared.written.filterKeys { key -> key == ref || key == it })[it.tracker]?.firstOrNull() ?: Close(it, 0.0, emptyList()) }
            listOfNotNull(asked) + trackers.flatMap { near[it.name].orEmpty() }.filter { it.ref != named }
        }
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

/** What the notice says of an answer, and whether it is an alert. */
internal class Told(val text: String, val failed: Boolean = false)

/** The answers to the proposals and the page of the closest work items (product R22 to R24, R70, R72), over the [trackers] of a product; none is there with one tracker (R2). */
internal fun Route.sameWorkPages(trackers: List<Reached>, store: LocalStore, notice: Notice, same: SameWorks, links: ConfirmedLinks, today: () -> LocalDate) {
    // Two clicks at once would both find the proposal.
    val answering = Mutex()
    val profiles = trackers.map { it.profile }

    /** These work items of the product, by their names. */
    fun cached(items: Map<Reached, List<WorkItem>>) = items.flatMap { (one, all) -> all.map { one.ref(it.number) to it } }.toMap()

    /**
     * Keeps what the [form] says of a proposal, or of two work items by hand, and writes it where the page said (product R24); or takes an answer
     * back, or writes one given before. What the notice says, `null` when it is about nothing that is proposed or answered any more.
     */
    suspend fun answer(form: Parameters): Told? {
        val refs = form.getAll("item").orEmpty().mapNotNull(ItemRef::parse).distinct()
        val named = refs.joinToString(", ")
        val answers = store.answersOf(profiles)
        val given = answers.firstOrNull { it.pair == refs.toSet() }
        val items = store.itemsOf(trackers, same.found() + refs)
        fun told(key: String, sent: List<LinkOutcome>, words: String): Told {
            val text = message(key, named, words)
            // A dry run says that nothing was sent: so it must be.
            return Told(if (sent.any { it.held } && sent.none { it.sent }) message("held.notice", text) else text, sent.any { it.failed })
        }
        if (form["answer"] == "back") {
            if (given == null) return null
            val place = links.held(listOf(given), cached(items))[given]
            given.forget(store)
            val stays = place?.let { message("link.stays.$it", placeName(it, given.one, given.other)) }
            return Told(listOfNotNull(message("sameWork.done.back", named), stays).joinToString(" "))
        }
        LinkPlace.entries.firstOrNull { it.name.lowercase() == form["answer"] }?.let { place ->
            if (given == null) return null
            if (place !in links.places(given.said, given.one, given.other)) return Told(message("sameWork.done.written", named, message("link.notHere")), failed = true)
            val outcome = links.write(given.said, given.one, given.other, place)
            return told("sameWork.done.written", listOf(outcome), outcome.words)
        }
        if (refs.size < 2) return null
        if (form["by"] == "hand") {
            val known = cached(items.filterKeys { it in compared(trackers) })
            if (refs.size > 2 || given != null || refs.any { it !in known } || refs[0].tracker == refs[1].tracker) return null
        } else if (same.proposals(items, store.linksOf(trackers, items)).orEmpty().none { it.work.items.containsAll(refs) }) return null
        // A choice carries its place, "blocks tracker"; a group has it by pair, in the field "place".
        val chosen = form["as"].orEmpty().split(' ')
        val what = if (form["answer"] == "refuse") "refused" else chosen[0]
        // Several are the same work or are not: what else two may be is asked of two.
        val (said, turned) = when (what) {
            "refused" -> Said.REFUSED to false
            "same" -> Said.SAME_WORK to false
            "moved", "moved-back" -> Said.MOVED to (what == "moved-back")
            "related", "related-back" -> Said.RELATED to (what == "related-back")
            "blocks", "blocked" -> Said.BLOCKS to (what == "blocked")
            else -> return null
        }
        if (refs.size > 2 && said != Said.REFUSED && said != Said.SAME_WORK) return null
        fun address(ref: ItemRef) = trackers.first { it.name == ref.tracker }.address(ref.number)
        val answered = answers.map { it.pair }.toSet()
        val pairs = refs.flatMapIndexed { place, one -> refs.drop(place + 1).map { one to it } }.filter { (one, other) -> setOf(one, other) !in answered }
            .map { (one, other) -> if (turned) other to one else one to other }
        val places = pairs.map { (one, other) -> links.places(said, one, other).firstOrNull() }
        val shown = pairs.map { (one, other) -> chosen.getOrNull(1) ?: form.getAll("place").orEmpty().firstOrNull { it.startsWith("$one $other ") }?.substringAfterLast(' ') }
        // The profile may have changed since: nothing is written where the person did not read it.
        if (said != Said.REFUSED && shown != places.map { it?.name?.lowercase() }) return Told(message("sameWork.done.changed", named), failed = true)
        // Kept before it is written: a write that fails loses nothing of what the person said.
        store.answerProposals(pairs.map { (one, other) -> AnsweredPair(address(one), address(other), said, "${today()}") })
        if (said == Said.REFUSED) return Told(message("sameWork.done.refused", named))
        val outcomes = pairs.zip(places) { (one, other), place -> links.write(said, one, other, place) }
        val words = if (pairs.size == 1) outcomes.single().words else pairs.zip(outcomes).joinToString("; ") { (pair, outcome) -> "${pair.first}, ${pair.second}${colon()}${outcome.words}" }
        return told(if (form["from"] == FROM_SEARCH) "similar.done" else "sameWork.done.kept", outcomes, words)
    }

    post(SAME_WORK_PAGE) {
        if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
        if (trackers.size < 2) return@post call.respond(HttpStatusCode.NotFound)
        val form = call.receiveParameters()
        val done = answering.withLock { withContext(Dispatchers.IO) { answer(form) } }
        if (done == null) notice.set(message("productRelease.answered"), failed = true) else notice.set(done.text, done.failed)
        call.seeOther(if (form["from"] == FROM_SEARCH) similarAddress(parseQueryString(form["back"].orEmpty())) else "/product#$PROPOSALS")
    }

    get(CLOSEST_PAGE) {
        if (trackers.size < 2) return@get call.respond(HttpStatusCode.NotFound)
        val asked = call.request.queryParameters["item"].orEmpty().trim()
        val ref = ItemRef.parse(asked)
        val with = call.request.queryParameters["with"].orEmpty().trim()
        suspend fun read(refs: Collection<ItemRef>) = withContext(Dispatchers.IO) { cached(store.itemsOf(trackers, refs.toSet())) }
        val asCached = read(listOfNotNull(ref, ItemRef.parse(with)))
        fun known(one: ItemRef?) = asCached[one]?.takeIf { compared(trackers).any { it.name == one!!.tracker } }
        val item = known(ref)
        val named = ItemRef.parse(with)?.takeIf { known(it) != null && it.tracker != ref?.tracker }
        val near = item?.let { same.closest(ref!!, named) }
        val cached = near.orEmpty().map { it.ref }.let { close -> if (asCached.keys.containsAll(close)) asCached else read(asCached.keys + close) }
        val answers = if (item == null) emptyList() else withContext(Dispatchers.IO) { store.answersOf(profiles) }.filter { ref in it.pair }
        val held = withContext(Dispatchers.IO) { links.held(answers, cached) }
        val taking = call.taking(trackers, store)
        val said = notice.take()
        call.respondHtml {
            pageHead(message("closest.pageTitle"))
            page("/product", call.viewer, WIDE) {
                pageTitle(message("closest.heading"), line = null) { a(href = "/product", classes = LINK_BUTTON) { +message("closest.back") } }
                lastNotice(said, call.viewer)
                closestForm(asked)
                when {
                    asked.isEmpty() -> return@page
                    item == null -> empty(message("closest.unknown", asked))
                    near == null -> empty(message("sameWork.comparing"))
                    else -> {
                        leftOut(same.older)
                        if (near.isEmpty()) empty(message("closest.none", asked)) else closestTable(ref!!, item, near, cached, answers, held, links.takeIf { call.writes }, taking)
                        if (call.writes) otherForm(ref!!, with, message(if (known(ItemRef.parse(with)) == null) "closest.unknown" else "closest.sameTracker", with).takeIf { with.isNotEmpty() && named == null })
                    }
                }
            }
        }
    }
}

private fun closenessText(value: Double) = decimal(value, 2)

private fun far(ref: ItemRef, item: WorkItem) = FarItem(item.webUrl, item.title, if (item.state == WorkItemState.CLOSED) BlockerStatus.CLOSED else BlockerStatus.OPEN, ref)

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

/** The field that adds a work item to those that are close to [ref], to say by hand what the two are (product R72); [wrong] is what is wrong with the one [asked]. */
private fun FlowContent.otherForm(ref: ItemRef, asked: String, wrong: String?) {
    form(action = CLOSEST_PAGE, method = FormMethod.get, classes = "controls") {
        hiddenInput(name = "item") { value = "$ref" }
        label {
            +"${message("closest.with")} "
            input(type = InputType.text, name = "with") {
                value = asked
                required = true
            }
        }
        button(type = ButtonType.submit) { +message("closest.add") }
    }
    if (wrong != null) empty(wrong)
}

/** The work items [near] to [ref], each with the form that says what the two are, or with what was said of them (product R72); without form when [links] is `null`, for who may not write. */
private fun FlowContent.closestTable(ref: ItemRef, item: WorkItem, near: List<Close>, cached: Map<ItemRef, WorkItem>, answers: List<Answer>, held: Map<Answer, LinkPlace>, links: ConfirmedLinks?, taking: Taking?) {
    p { far(far(ref, item), titled = true) }
    val columns = listOfNotNull(
        Column<Close>(message("product.column.item"), Kind.MAIN) { far(far(it.ref, cached.getValue(it.ref)), titled = true) },
        Column(message("closest.column.words"), Kind.TEXT, 2) { +it.words.joinToString(", ") },
        Column(message("closest.column.closeness"), Kind.NUMBER) { +closenessText(it.closeness) },
        links?.let {
            Column<Close>(message("productRelease.column.answer"), Kind.CONTROLS) { one ->
                val given = answers.firstOrNull { one.ref in it.pair }
                if (given != null) +"${given.one} ${message("sameWork.said.${given.said}")} ${given.other}${where(given, held[given])}"
                else form(action = SAME_WORK_PAGE, method = FormMethod.post, classes = "controls") {
                    hiddenInput(name = "by") { value = "hand" }
                    pairAnswer(ref, one.ref, null, links)
                }
                taking?.offer(this, one.ref, cached[one.ref])
            }
        },
    )
    dataTable(columns, near.filter { it.ref in cached }, name = message("closest.heading"), id = "closest-items")
    val asks = links != null && near.any { one -> one.ref in cached && answers.none { one.ref in it.pair } }
    note { +listOfNotNull(message("closest.note"), message("sameWork.note.writes").takeIf { asks }).joinToString(" ") }
}

/** What "Product" shows of the same work in several trackers (product R44): the [proposals], `null` while HERMES compares the texts, the field of R22, and the [answers] given, where the trackers [hold][held] them, with the forms to who may write, for whom [links] says where. */
internal fun FlowContent.sameWorks(proposals: List<Proposed>?, answers: List<Answer>, held: Map<Answer, LinkPlace>, items: Map<Reached, List<WorkItem>>, links: ConfirmedLinks?) {
    if (proposals.isNullOrEmpty()) {
        h2 { +message("sameWork.table") }
        empty(message(if (proposals == null) "sameWork.comparing" else "sameWork.none"), id = PROPOSALS)
    } else {
        proposalTable(proposals, links)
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
                +" · ${answer.day}${where(answer, held[answer])} "
                if (links != null) form(action = SAME_WORK_PAGE, method = FormMethod.post, classes = "controls") {
                    val refs = listOf(answer.one, answer.other)
                    for (ref in refs) hiddenInput(name = "item") { value = "$ref" }
                    if (answer !in held && refs.all { it in cached }) for (place in links.offered(answer)) answerButton(place.name.lowercase(), message("link.write.$place", placeName(place, answer.one, answer.other)), refs)
                    answerButton("back", message("productRelease.takeBack"), refs)
                }
            }
        }
    }
}

/** Where an [answer] is written, after what was said; nothing of a refusal, which there is nothing to write of. */
private fun where(answer: Answer, place: LinkPlace?): String = if (answer.said == Said.REFUSED) "" else " · ${placeWords(place, answer.one, answer.other)}"

private fun FlowContent.answerButton(value: String, text: String, refs: List<ItemRef>) = button(type = ButtonType.submit, name = "answer") {
    this.value = value
    attributes["aria-label"] = "$text${colon()}${refs.joinToString(", ")}"
    +text
}

private fun FlowContent.proposalTable(proposals: List<Proposed>, links: ConfirmedLinks?) {
    val writes = links != null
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
        Column<Proposed>(message("productRelease.column.answer"), Kind.CONTROLS) { answerForm(it, rows.getValue(it), links!!) }.takeIf { writes },
    )
    dataTable(columns, shown, caption = message("sameWork.table"), id = PROPOSALS)
    note { +listOfNotNull(message("sameWork.more", proposals.size, shown.size).takeIf { proposals.size > shown.size }, message("sameWork.note"), message("sameWork.note.writes").takeIf { writes }).joinToString(" ") }
}

/** The answer to a proposal (product R23): what the two work items are, or, of three or more, whether those ticked are the same work; each with where the [links] write it (R24). */
private fun FlowContent.answerForm(one: Proposed, name: String, links: ConfirmedLinks) = form(action = SAME_WORK_PAGE, method = FormMethod.post, classes = "controls") {
    id = name
    val refs = one.items.map { it.first }
    if (refs.size > 2) {
        hiddenInput(name = "as") { value = "same" }
        val pairs = refs.flatMapIndexed { place, ref -> refs.drop(place + 1).map { ref to it } }
        val written = pairs.mapNotNull { (ref, other) ->
            links.places(Said.SAME_WORK, ref, other).firstOrNull()?.let {
                hiddenInput(name = "place") { value = "$ref $other ${it.name.lowercase()}" }
                "$ref, $other${colon()}${placeWords(it, ref, other)}"
            }
        }
        val rest = message(if (written.isEmpty()) "link.hermes" else "link.others").takeIf { written.size < pairs.size }
        span(SECONDARY) { +(written + listOfNotNull(rest)).joinToString("; ") }
        answerButton("confirm", message("sameWork.same"), refs)
    } else {
        pairAnswer(refs[0], refs[1], if (one.moved == null) "same" else if (one.moved == refs[0]) "moved" else "moved-back", links)
    }
    answerButton("refuse", message("sameWork.refuse"), refs)
}

/**
 * What the work item [first] is for the [second], one to choose, each with where the [links] write it, in few words as a phone cuts a long choice (product R23, R24): the [chosen] one first,
 * else "related" beside a request, which is seldom the very same work.
 */
private fun FORM.pairAnswer(first: ItemRef, second: ItemRef, chosen: String?, links: ConfirmedLinks) {
    val refs = listOf(first, second)
    for (ref in refs) hiddenInput(name = "item") { value = "$ref" }
    fun choice(value: String, said: Said, one: ItemRef, other: ItemRef): Pair<String, String> {
        val text = message("sameWork.as.${said.name.lowercase().substringBefore('_')}", "$one", "$other")
        val place = links.places(said, one, other).firstOrNull()
        return listOfNotNull(value, place?.name?.lowercase()).joinToString(" ") to if (place == null) text else "$text${colon()}${message("link.written.TRACKER", placeName(place, one, other))}"
    }
    val related = links.related(first, second).map { (one, other) -> choice(if (one == first) "related" else "related-back", Said.RELATED, one, other) }
    val choices = listOf(choice("same", Said.SAME_WORK, first, second), choice("moved", Said.MOVED, first, second), choice("moved-back", Said.MOVED, second, first)) +
        related + listOf(choice("blocks", Said.BLOCKS, first, second), choice("blocked", Said.BLOCKS, second, first))
    val shown = chosen ?: if (refs.any(links::follows)) related.first().first.substringBefore(' ') else "same"
    select {
        name = "as"
        attributes["aria-label"] = "${message("sameWork.as")}${colon()}${refs.joinToString(", ")}"
        for ((value, text) in choices) option {
            this.value = value
            if (value.substringBefore(' ') == shown) selected = true
            +text
        }
    }
    answerButton("confirm", message("sameWork.confirm"), refs)
}
