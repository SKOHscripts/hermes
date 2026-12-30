package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.writes
import com.skohscripts.hermes.core.dependencies.BlockerStatus
import com.skohscripts.hermes.core.product.FarItem
import com.skohscripts.hermes.core.product.ItemRef
import com.skohscripts.hermes.core.product.Waiting
import com.skohscripts.hermes.core.product.WaitingTracker
import com.skohscripts.hermes.core.product.waitingElsewhere
import com.skohscripts.hermes.core.profile.Access
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.queues.workflowState
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.html.respondHtml
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate as Day
import kotlinx.html.FlowContent
import kotlinx.html.h2
import kotlinx.html.li
import kotlinx.html.p
import kotlinx.html.span
import kotlinx.html.ul
import java.time.LocalDate

/** The days, today included, over which the page counts what was closed (product R44). */
private const val CLOSED_DAYS = 28L

/**
 * The capabilities that a connector may lack and whose absence hides something of a page (product R47): the sentence that
 * says it, and the trackers it hides something of.
 */
internal val LACKS: Map<Capability, Pair<String, (Reached) -> Boolean>> = mapOf(
    Capability.START_DATES to ("product.lacks.startDates" to { one -> Part.RELEASES in one.profile.deliveryTracker.parts }),
    Capability.ATTACHMENTS to ("product.lacks.attachments" to { one -> Part.RELEASES in one.profile.deliveryTracker.parts }),
    // A tracker that is only read gets no write anyway: its access says it, not its provider.
    Capability.RELATED_LINKS to ("product.lacks.relatedLinks" to { one -> one.tracker.writes && Part.LINKS in one.profile.deliveryTracker.parts }),
    Capability.MOVED_ITEMS to ("product.lacks.movedItems" to { one -> Part.LINKS in one.profile.deliveryTracker.parts }),
)

/** A row of the trackers (product R44); [open], [closed] and [next] are `null` when the page does not say them, and an [aside] one, once read, has its list apart (R48). */
private class TrackerRow(val of: Reached, val refreshedAt: String, val open: Int?, val closed: Int?, val next: String?, val aside: Boolean)

/** A row of the waits (product R26): the [wait], the [blocker] as its tracker has it, `null` when not read, its [state], and its chance in 100 to be closed within six months (machine-learning R71). */
internal class WaitingRow(val wait: Waiting, val blocker: WorkItem?, val state: String, val closesSoon: Int? = null)

/**
 * The page "Product" of a product of several trackers (product R44): its trackers, what waits for another tracker (R26),
 * its releases (R29) and what the providers lack (R47), from the cache alone. A product of one tracker has none (R2).
 */
internal fun Application.productPage(trackers: List<Reached>, store: LocalStore, notice: Notice, insights: Insights? = null, err: (String) -> Unit = {}, today: () -> LocalDate = LocalDate::now) {
    routing {
        val same = insights?.same ?: SameWorks(trackers, store, today)
        val written = ConfirmedLinks(trackers, store)
        productReleasePages(trackers, store, notice, insights, err, today)
        sameWorkPages(trackers, store, notice, same, written, today)
        peoplePages(trackers, store, notice, today)
        get("/product") {
            if (trackers.size < 2) return@get call.respond(HttpStatusCode.NotFound)
            val day = today()
            val items = same.found().let { named -> withContext(Dispatchers.IO) { store.itemsOf(trackers, named) } }
            val (rows, waits) = withContext(Dispatchers.IO) { trackers.map { trackerRow(it, items.getValue(it), store, day) } to waitingRows(trackers, items, store, day) { times(it, call.viewer, Day.parse("$day")) } }
            val (book, lines) = withContext(Dispatchers.IO) { store.releaseBook(trackers, items)!!.let { book -> book to book.counts.map { book.line(it, Day.parse("$day")) } } }
            val releases = store.datedReleases(trackers, items, lines, Day.parse("$day"), call.viewer, waits)
            val links = withContext(Dispatchers.IO) { store.linksOf(trackers, items) }
            val proposals = same.proposals(items, links)
            val answers = withContext(Dispatchers.IO) { store.answersOf(trackers.map { it.profile }) }
            val who = if (call.saysWhoIsWho) withContext(Dispatchers.IO) { store.whoIsWho(items) } else null
            val held = withContext(Dispatchers.IO) { written.held(answers, items.flatMap { (one, all) -> all.map { one.ref(it.number) to it } }.toMap()) }
            val lacks = trackers.flatMap { one ->
                LACKS.filter { (capability, lack) -> capability !in one.tracker.capabilities && lack.second(one) }
                    .map { one.said(message(it.value.first, one.profile.deliveryTracker.provider)) } +
                    listOfNotNull(one.tracker.pages?.let { one.said(message("product.lacks.paged", one.profile.deliveryTracker.provider)) })
            }
            val said = notice.take()
            // What one tracker alone cannot show: the insights about two or more (insights § Where an insight is shown).
            val block = insights.block(call, store) { insight -> insight.ofSeveralTrackers }
            call.respondHtml {
                pageHead(message("product.pageTitle"))
                page("/product", call.viewer, WIDE) {
                    pageTitle(message("product.heading"), line = null) { refreshButton("/product", emptyList()) }
                    lastNotice(said, call.viewer)
                    block?.invoke(this)
                    trackerTable(rows, call.viewer.picks())
                    waitingTable(waits, (trackers - listed(trackers).toSet()).mapNotNull { it.name })
                    productReleases(book, releases, call.writes)
                    sameWorks(proposals, answers, held, items, written.takeIf { call.writes })
                    leftOut(same.older)
                    who?.let { whoIsWho(it) }
                    if (lacks.isNotEmpty()) {
                        h2 { +message("product.lacks") }
                        ul { for (lack in lacks) li { +lack } }
                    }
                }
            }
        }
    }
}

/** Those whose work items the page "Work items" lists, and which take part in the links (product R48): the waits are read in them. */
internal fun listed(trackers: List<Reached>) = trackers.filter { it.profile.deliveryTracker.parts.containsAll(listOf(Part.BACKLOG, Part.LINKS)) }

private fun trackerRow(of: Reached, items: List<WorkItem>, store: LocalStore, today: LocalDate): TrackerRow {
    val delivery = of.profile.deliveryTracker
    val refreshedAt = store.refreshTime(delivery)
    val counted = Part.BACKLOG in delivery.parts && refreshedAt != null
    val since = today.minusDays(CLOSED_DAYS - 1).toString()
    // What is all closed is to close, not to come.
    val done = items.groupBy { it.milestone }.filterValues { own -> own.none { it.state == WorkItemState.OPEN } }.keys
    val next = store.milestones(delivery.apiUrl, delivery.project).filter { Part.RELEASES in delivery.parts && it.open && it.title !in done }
        .minWithOrNull(compareBy({ it.dueDate == null }, { it.dueDate }, { it.title }))
    return TrackerRow(
        of, refreshedAt ?: store.firstReading(delivery, "refresh.whole.short") ?: message("refresh.never"),
        items.count { it.state == WorkItemState.OPEN }.takeIf { counted },
        items.count { it.state == WorkItemState.CLOSED && it.closedAt.orEmpty().take(10) >= since }.takeIf { counted },
        next?.let { listOfNotNull(it.title, it.dueDate).joinToString(" · ") }, aside = Part.BACKLOG !in delivery.parts && refreshedAt != null,
    )
}

internal fun waitingRows(trackers: List<Reached>, items: Map<Reached, List<WorkItem>>, store: LocalStore, today: LocalDate, times: (Reached) -> Times? = { null }): List<WaitingRow> {
    val learned = trackers.associateWith(times)
    val links = store.linksOf(trackers, items)
    val byRef = trackers.flatMap { one -> items.getValue(one).map { ItemRef(one.name, it.number) to (one to it) } }.toMap()
    return waitingElsewhere(listed(trackers).map { WaitingTracker(it.name!!, items.getValue(it), links.getValue(it).blockers) }, Day.parse("$today")).map { wait ->
        val (of, item) = byRef[wait.blocker.ref] ?: (null to null)
        val state = item?.let { workflowState(it.labels, of!!.profile.dependencies?.workflowStates.orEmpty()) }
            ?: message(if (wait.blocker.status == BlockerStatus.UNREAD) "product.state.unread" else "product.state.open")
        WaitingRow(wait, item, state, item?.let { learned[of]?.closesSoon(it) })
    }
}

private fun FlowContent.trackerTable(rows: List<TrackerRow>, picks: Boolean) {
    fun column(name: String, kind: Kind, rank: Int? = null, cell: FlowContent.(TrackerRow) -> Unit) = Column(message(name), kind, rank, cell = cell)
    val columns = listOf(
        column("backlog.column.tracker", Kind.MAIN) { span(MONO) { +it.of.name.orEmpty() } },
        column("product.column.provider", Kind.TEXT, 4) { +it.of.profile.deliveryTracker.provider },
        column("product.column.access", Kind.TEXT, 3) { +message(if (it.of.profile.deliveryTracker.access == Access.WRITE) "product.access.write" else "product.access.read") },
        column("product.column.read", Kind.DATE, 3) { +it.refreshedAt },
        column("product.column.open", Kind.NUMBER) { row ->
            row.of.name?.takeIf { picks && row.aside }?.let { openItemsLink(it, message("product.open.see"), message("backlog.aside.see", it)) } ?: +(row.open?.toString() ?: NO_VALUE)
        },
        column("product.column.closed", Kind.NUMBER, 2) { +(it.closed?.toString() ?: NO_VALUE) },
        column("product.column.next", Kind.TEXT, 2) { +(it.next ?: NO_VALUE) },
    )
    dataTable(columns, rows, caption = message("product.trackers"), id = "trackers")
}

internal fun FlowContent.waitingTable(rows: List<WaitingRow>, notHere: List<String>) {
    fun column(name: String, kind: Kind, rank: Int? = null, cell: FlowContent.(WaitingRow) -> Unit) = Column(message(name), kind, rank, cell = cell)
    fun FlowContent.leftOut() {
        if (notHere.isNotEmpty()) p(SECONDARY) { +message("product.waiting.notHere", notHere.joinToString(", ")) }
    }
    if (rows.isEmpty()) {
        h2 { +message("product.waiting") }
        leftOut()
        empty(message("product.waiting.none"), id = "waiting")
        return
    }
    val chances = rows.any { it.closesSoon != null }
    val columns = listOfNotNull(
        column("product.column.item", Kind.MAIN) { far(FarItem(it.wait.item.webUrl, it.wait.item.title, ref = ItemRef(it.wait.tracker, it.wait.item.number)), titled = true) },
        column("product.column.blockedBy", Kind.TEXT) { far(it.wait.blocker, titled = true) },
        column("product.waiting.state", Kind.TEXT, 2) { +it.state },
        column("product.waiting.assignee", Kind.TEXT, 3) { +(it.blocker?.assignees?.joinToString(", ")?.ifEmpty { null } ?: NO_VALUE) },
        column("product.waiting.release", Kind.TEXT, 2) { dated(it.blocker?.let { item -> listOfNotNull(item.milestone, item.milestoneDueDate).joinToString(" · ") }?.ifEmpty { null } ?: NO_VALUE) },
        column("product.column.days", Kind.NUMBER) { +(it.wait.days?.toString() ?: NO_VALUE) },
        column("notBefore.chances", Kind.NUMBER, 2) { +(it.closesSoon?.let { chance -> message("notBefore.chance", chance) } ?: NO_VALUE) }.takeIf { chances },
    )
    dataTable(columns, rows, caption = message("product.waiting"), id = "waiting")
    leftOut()
    if (chances) chancesNote()
    note { +message("product.waiting.note") }
}
