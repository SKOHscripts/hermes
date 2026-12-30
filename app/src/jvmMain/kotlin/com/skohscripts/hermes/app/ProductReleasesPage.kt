package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.MilestoneChange
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.forecast.BurnPoint
import com.skohscripts.hermes.core.forecast.FlowItem
import com.skohscripts.hermes.core.forecast.Risk
import com.skohscripts.hermes.core.forecast.burnSeries
import com.skohscripts.hermes.core.forecast.burnupChart
import com.skohscripts.hermes.core.forecast.flowItems
import com.skohscripts.hermes.core.forecast.reconstructBurn
import com.skohscripts.hermes.core.insights.LateRelease
import com.skohscripts.hermes.core.product.CountedItem
import com.skohscripts.hermes.core.product.CountedPart
import com.skohscripts.hermes.core.product.FarItem
import com.skohscripts.hermes.core.product.ItemRef
import com.skohscripts.hermes.core.product.Lack
import com.skohscripts.hermes.core.product.PartKind
import com.skohscripts.hermes.core.product.PartState
import com.skohscripts.hermes.core.product.PRODUCT
import com.skohscripts.hermes.core.product.ProductRelease
import com.skohscripts.hermes.core.product.ReleaseCount
import com.skohscripts.hermes.core.product.ReleaseCounter
import com.skohscripts.hermes.core.product.ReleaseGrowth
import com.skohscripts.hermes.core.product.ReleasePart
import com.skohscripts.hermes.core.product.ReleaseProposal
import com.skohscripts.hermes.core.product.ReleaseSource
import com.skohscripts.hermes.core.product.releaseGrowth
import com.skohscripts.hermes.core.product.releaseProposals
import com.skohscripts.hermes.core.product.sharedMilestones
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.core.writes
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.encodeURLParameter
import io.ktor.server.application.ApplicationCall
import io.ktor.server.html.respondHtml
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate as Day
import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.FlowOrPhrasingContent
import kotlinx.html.FormMethod
import kotlinx.html.InputType
import kotlinx.html.a
import kotlinx.html.button
import kotlinx.html.details
import kotlinx.html.dl
import kotlinx.html.div
import kotlinx.html.fieldSet
import kotlinx.html.form
import kotlinx.html.h2
import kotlinx.html.hiddenInput
import kotlinx.html.id
import kotlinx.html.input
import kotlinx.html.label
import kotlinx.html.legend
import kotlinx.html.li
import kotlinx.html.p
import kotlinx.html.section
import kotlinx.html.span
import kotlinx.html.summary
import kotlinx.html.ul
import java.time.LocalDate

/** The addresses of the product releases (product § Interfaces). */
private const val PRODUCT_RELEASES = "/product/releases"

internal fun productReleaseAddress(id: Long) = "$PRODUCT_RELEASES/$id"

/** A tracker of a release as its table names it, without a source when the profile no longer lists it. */
private fun CountedPart.tracker() = source?.name ?: part.project

/** The name of a milestone or of a parent among those of several trackers: "2.0 · lib". */
private fun CountedPart.named() = "$title · ${tracker()}"

/**
 * A product release as the pages show it on [today]: what it [count]s, what was recorded of it on some [days], the work items that were
 * there [first], and its [growth], which the history of the trackers [unread] would give (product R69).
 */
internal class ReleaseLine(val count: ReleaseCount, private val days: List<BurnPoint>, private val first: List<FlowItem>, val growth: ReleaseGrowth?, val unread: List<String>, private val today: Day) {
    val release: ProductRelease get() = count.release

    /** Its burn-up (product R69). */
    val series: List<BurnPoint> get() = burnSeries(reconstructBurn(first, today), days)

    /** How it stands (product R67), without any date to come: `null` while it is in progress. */
    val risk: Risk? = when {
        count.items.isEmpty() -> Risk.EMPTY
        count.open == 0 -> Risk.DONE
        count.due.let { it != null && it.date < today } -> Risk.OVERDUE
        else -> null
    }
}

/** What the product releases of the store, [all] of them, are read from, and what each one counts: one reading of the cache, over the [sources] of all the trackers (product R29 to R31). */
internal class ReleaseBook(val sources: List<ReleaseSource>, all: List<ProductRelease>, private val store: LocalStore, private val historyless: Set<String>) {
    /** Those that have a part in this product: the store may hold those of another one. */
    val known: List<ProductRelease> = all.filter { one -> one.parts.any { part -> sources.any { it.tracker == part.tracker && it.project == part.project } } }
    private val counter = ReleaseCounter(sources)
    val aside: List<ProductRelease> get() = known.filter { it.aside }
    val counts: List<ReleaseCount> by lazy { known.filter { !it.aside }.map(counter::count) }
    val proposals: List<ReleaseProposal> get() = releaseProposals(sources, known)
    val past: List<ReleaseProposal> get() = releaseProposals(sources, known, past = true)

    fun line(count: ReleaseCount, today: Day): ReleaseLine {
        val days = store.releaseDays(count.release.id)
        val seen = sources.flatMap { one -> store.releaseEntries(count.release.id, one.tracker, one.project).map { (number, day) -> ItemRef(one.name, number) to day } }.toMap()
        val growth = releaseGrowth(count, days.firstOrNull()?.date, seen, today)
        // Before the first record, the day of an entry is that of the history: without it, it is too often a creation day (forecast R32).
        val unread = if (growth == null || growth.start >= days.first().date) emptyList() else count.byTracker.map { it.first.name }.filter { it in historyless }
        // What came later was not there before: rebuilt with it, the scope would fall on the first day recorded.
        val first = if (days.isEmpty()) count.items.map { it.flow } else sources.flatMap { one -> flowItems(one.items.filter { seen[ItemRef(one.name, it.number)] == days.first().date }, one.workflowStates) }
        return ReleaseLine(count, days, first, growth, unread, today)
    }

    /** What [release] counts, set aside or not. */
    fun count(release: ProductRelease): ReleaseCount = counts.firstOrNull { it.release.id == release.id } ?: counter.count(release)

    /** The product releases that have each milestone, by its tracker and its title, the first made first. */
    val joined: Map<Pair<String?, String>, List<ProductRelease>> by lazy {
        counts.flatMap { one -> one.milestones.map { (it.source?.name to it.title) to one.release } }.groupBy({ it.first }, { it.second })
    }
}

/** The product releases over all the [trackers] of the product, from the cache (product R29 to R31); `null` with one tracker (R2). [read] holds the work items that the caller has already taken from it. */
internal fun LocalStore.releaseBook(trackers: List<Reached>, read: Map<Reached, List<WorkItem>> = emptyMap()): ReleaseBook? {
    if (trackers.size < 2) return null
    val items = trackers.associateWith { read[it] ?: workItemsOf(it) }
    val links = linksOf(trackers, items)
    val profiles = trackers.map { it.profile }
    val sources = trackers.map { one ->
        val settings = one.profile.deliveryTracker
        if (Part.RELEASES !in settings.parts) return@map ReleaseSource(one.name!!, settings.apiUrl, settings.project, listed = false)
        val hierarchy = hierarchy(settings)
        // As the page of the work items orders them (backlog R20, product R18).
        val parents = hierarchy?.parents.orEmpty().mapValues { one.ref(it.value) } + links.getValue(one).parents.mapNotNull { (child, parent) -> parent.ref?.let { child to it } }
        val lacks = if (refreshedAt(settings.apiUrl, settings.project) == null) setOf(Lack.NEVER_READ) else setOfNotNull(
            Lack.HIERARCHY.takeIf { hierarchy == null || hierarchy.failure != null },
            Lack.LINKS.takeIf { one.takesLinks && !linksRead(settings) },
        )
        ReleaseSource(
            one.name!!, settings.apiUrl, settings.project, items.getValue(one), milestones(settings.apiUrl, settings.project), parents,
            one.profile.dependencies?.workflowStates.orEmpty(), one.profile.dependencies?.nearFinalStates.orEmpty(), movedTo(one.profile, profiles), lacks,
            shares = settings.provider == "gitlab",
        )
    }
    val historyless = trackers.filter { Capability.HISTORY in it.tracker.capabilities && historyReadAt(it.profile.deliveryTracker.apiUrl, it.profile.deliveryTracker.project) == null }
    return ReleaseBook(sources, productReleases(), this, historyless.mapNotNull { it.name }.toSet())
}

/** [releaseBook], with what the caller has [read], when a product release that is not set aside has something to say on a page about something else. */
internal fun LocalStore.keptReleases(trackers: List<Reached>, read: Map<Reached, List<WorkItem>> = emptyMap()): ReleaseBook? = if (trackers.size < 2 || productReleases().all { it.aside }) null else releaseBook(trackers, read)

/** Records what each product release counts on [today] (product R69), but for those that a tracker keeps from being counted whole. */
internal fun LocalStore.recordReleases(trackers: List<Reached>, today: Day) {
    for (one in keptReleases(trackers)?.counts.orEmpty()) if (one.complete) {
        recordRelease(one.release.id, BurnPoint(today, one.open, one.closed), one.items.groupBy({ it.source.tracker to it.source.project }) { it.item.number })
    }
}

/** What a refresh does of the product releases (product R29, R69): it makes one of each milestone that the provider shares, then records what each one counts. */
internal fun LocalStore.followReleases(trackers: List<Reached>, today: Day = Day.parse("${LocalDate.now()}")) {
    val book = releaseBook(trackers) ?: return
    for (same in sharedMilestones(book.sources, book.known)) saveProductRelease(ProductRelease(0, same.first().title, same.map { it.part }))
    recordReleases(trackers, today)
}

/** The value of a part in a form: what tells it from any other, whatever its title holds. */
private fun ReleasePart.value() = "${kind.name} $number $tracker $project $title"

/** The value of a past release in its form (product R68): one whose milestones changed since is another one. */
private fun ReleaseProposal.value() = parts.joinToString(" + ") { it.value() }

/** The page of a product release (product R67) and the forms that make, answer for and change one (product R68), which write in [store] only, but for that of its due dates. */
internal fun Route.productReleasePages(trackers: List<Reached>, store: LocalStore, notice: Notice, insights: Insights?, err: (String) -> Unit, today: () -> LocalDate) {
    fun day() = Day.parse("${today()}")
    // Two clicks at once would both find the proposal, and make two releases that nothing deletes.
    val writing = Mutex()

    get("$PRODUCT_RELEASES/{id}") {
        val items = withContext(Dispatchers.IO) { trackers.associateWith { store.workItemsOf(it) } }
        val (book, release) = withContext(Dispatchers.IO) { store.releaseBook(trackers, items).let { book -> book to book?.known?.firstOrNull { "${it.id}" == call.parameters["id"] } } }
        if (book == null || release == null) return@get call.respond(HttpStatusCode.NotFound)
        val asked = Asked(call.parameters["by"], call.parameters["due"], call.parameters.getAll("without").orEmpty())
        val line = withContext(Dispatchers.IO) { book.line(book.count(release), day()) }
        val dates = store.productDates(trackers, items, day(), call.viewer)
        // The forecast is computed off the request thread (forecast § Non-functional requirements).
        val dated = withContext(Dispatchers.Default) { dates.of(line, asked) }
        val counted = line.count.items.map { it.ref }.toSet()
        val block = insights.block(call, store) { insight -> insight.release?.product?.id == release.id || insight.ofWorkItems && insight.items.any { it.ref in counted } }
        val shown = line.count.parts.mapNotNull { it.source }.plus(line.count.byTracker.map { it.first }).map { it.name }.toSet().let { names -> trackers.filter { it.name in names } }
        val (lines, old) = withContext(Dispatchers.IO) { shown.map { it to store.refreshTime(it.profile.deliveryTracker) } to store.oldReadings(shown) }
        val filled = call.request.queryParameters.filledDue()
        // The insight names the milestones that move: an address that asks for another day has no such form.
        val late = if (filled == null || insights == null || !call.manages) null else insights.current().insights.firstNotNullOfOrNull { one -> one.insight.release?.takeIf { it.product?.id == release.id && "${it.date}" == filled } }
        val said = notice.take()
        call.respondHtml {
            pageHead(message("productRelease.pageTitle", release.name))
            page("/product", call.viewer, WIDE) {
                pageTitle(message("productRelease.heading", release.name), line = { projectLines(lines, { it.first }) { refreshed(it.second) } }) {
                    refreshButton(productReleaseAddress(release.id), emptyList())
                    a(href = "/product", classes = LINK_BUTTON) { +message("productRelease.all") }
                }
                lastNotice(said, call.viewer)
                oldReadingsLine(old)
                late?.let { datesForm(it, line.count, trackers) }
                releaseBody(dated, dates, book, asked, block, day())
                if (call.writes) changeForms(release, line.count, book, filled)
            }
        }
    }

    /** Keeps the [releases], records what they count now and gives their ids. */
    fun save(releases: List<ProductRelease>): List<Long> {
        val ids = releases.map(store::saveProductRelease)
        store.recordReleases(trackers, day())
        // What they are made of now may make them past releases, or no longer (product R35).
        trackers.firstNotNullOfOrNull { it.record }?.replay()
        return ids
    }

    /** Keeps [release] and says [done]: the address of its page. */
    fun keep(release: ProductRelease, done: String): String {
        val id = save(listOf(release)).single()
        notice.set(message(done, release.name))
        return if (release.aside) "/product" else productReleaseAddress(id)
    }

    /** Makes a product release of each of the past ones that a [form] has ticked, all of them or none, and goes back to "Product". */
    fun makePast(form: Parameters, book: ReleaseBook): String {
        val ticked = form.getAll("past").orEmpty().toSet()
        val chosen = book.past.filter { it.value() in ticked }
        if (ticked.isEmpty() || chosen.size < ticked.size) {
            notice.set(message(if (ticked.isEmpty()) "productRelease.past.none" else "productRelease.answered"), failed = true)
        } else {
            save(chosen.map { ProductRelease(0, it.name, it.parts) })
            notice.set(message("productRelease.past.made", chosen.size))
        }
        return "/product"
    }

    /** Moves the due dates that a [form] ticks among those of what [count] counts (product R68), and says what came of each: one that fails stops none of the others. */
    suspend fun moveDates(form: Parameters, count: ReleaseCount): Said {
        val offered = count.milestones.mapNotNull { part -> trackers.first { it.name == part.source!!.name }.takeIf { of -> of.tracker.writes && part.release!!.let { it.open && it.number != 0L } }?.let { part.part.value() to (it to part) } }.toMap()
        val dates = form.getAll("move").orEmpty().distinct().associateWith { form[dueField(it)].orEmpty().trim() }
        val wrong = when {
            dates.isEmpty() -> "productRelease.dates.none"
            dates.keys.any { it != BY_HAND && it !in offered } -> "productRelease.gone"
            dates.values.any { runCatching { Day.parse(it) }.isFailure } -> "milestones.badDate"
            else -> null
        }
        if (wrong != null) return Said(message(wrong), failed = true)
        var failed = false
        val said = dates.map { (which, date) ->
            if (which == BY_HAND) {
                withContext(Dispatchers.IO) { save(listOf(count.release.copy(dueDate = date))) }
                return@map message("productRelease.dates.kept", count.release.name, date)
            }
            val (of, part) = offered.getValue(which)
            try {
                val (saved, held) = of.writeMilestone(store) { updateMilestone(part.release!!.number, MilestoneChange(dueDate = date)) }
                of.said(held ?: message("milestones.changed", saved.title))
            } catch (e: TrackerException) {
                failed = true
                of.said(message("milestones.failed", e.message.orEmpty())).also { err("milestones: $it") }
            }
        }
        return Said(said.joinToString(" "), failed)
    }

    /** The product release that a [form] asks for, over [before] when it changes one; `null`, with a notice, when something of it is wrong. */
    fun asked(form: Parameters, book: ReleaseBook, before: ProductRelease?): ProductRelease? {
        val offered = (book.sources.filter { it.listed }.flatMap { it.releases }.map { it.part } + before?.parts.orEmpty()).associateBy { it.value() }
        val ticked = form.getAll("part").orEmpty().distinct()
        val typed = form["parents"].orEmpty().split(',', ' ', '\n', '\r', '\t').filter(String::isNotEmpty).distinct()
        val parents = typed.associateWith { text ->
            val ref = ItemRef.parse(text)
            val source = book.sources.firstOrNull { it.listed && it.name == ref?.tracker }
            source?.items?.firstOrNull { it.number == ref!!.number }?.let { ReleasePart(source.tracker, source.project, PartKind.PARENT, it.number, it.title) }
        }
        val name = form["name"].orEmpty().trim()
        val due = form["dueDate"].orEmpty().trim()
        val parts = (ticked.mapNotNull { offered[it] } + parents.values.filterNotNull()).distinctBy { it.key }
        val wrong = when {
            name.isEmpty() -> message("productRelease.noName")
            due.isNotEmpty() && runCatching { Day.parse(due) }.isFailure -> message("milestones.badDate")
            ticked.any { it !in offered } -> message("productRelease.gone")
            parents.any { it.value == null } -> message("productRelease.noParent", parents.filterValues { it == null }.keys.joinToString(", "))
            parts.isEmpty() -> message("productRelease.noPart")
            else -> return ProductRelease(before?.id ?: 0, name, parts, due.ifEmpty { null }, before?.aside ?: false)
        }
        notice.set(wrong, failed = true)
        return null
    }

    /** Answers a form that writes, with the releases of the product and the one of its address, if it has one. */
    suspend fun ApplicationCall.answer(write: (Parameters, ReleaseBook, ProductRelease?) -> String) {
        if (fromAnotherSite()) return respond(HttpStatusCode.Forbidden)
        val form = receiveParameters()
        val to = writing.withLock {
            withContext(Dispatchers.IO) {
                val book = store.releaseBook(trackers) ?: return@withContext null
                val id = parameters["id"]
                val release = book.known.firstOrNull { "${it.id}" == id }
                if (id != null && release == null) null else write(form, book, release)
            }
        }
        if (to == null) respond(HttpStatusCode.NotFound) else seeOther(to)
    }

    post(PRODUCT_RELEASES) {
        call.answer { form, book, _ ->
            val answer = form["answer"] ?: return@answer asked(form, book, null)?.let { keep(it, "productRelease.made") } ?: "/product"
            if (answer == "past") return@answer makePast(form, book)
            // What is not proposed any more, as after a second click, is answered already.
            val parts = form.getAll("part").orEmpty().toSet()
            val proposal = book.proposals.firstOrNull { one -> one.parts.map { it.value() }.toSet() == parts }
            val to = proposal?.to
            when {
                proposal == null -> "/product".also { notice.set(message("productRelease.answered"), failed = true) }
                answer != "together" -> keep(ProductRelease(0, proposal.name, proposal.parts, aside = true), "productRelease.apart")
                to != null -> keep(to.copy(parts = (to.parts + proposal.parts).distinctBy { it.key }), "productRelease.changed")
                else -> keep(ProductRelease(0, proposal.name, proposal.parts), "productRelease.made")
            }
        }
    }
    post("$PRODUCT_RELEASES/{id}") {
        call.answer { form, book, release ->
            val kept = asked(form, book, release!!)?.let { keep(it, "productRelease.changed") }
            if (kept != null && call.request.queryParameters["from"] == FROM_INSIGHTS) INSIGHTS_PAGE else kept ?: productReleaseAddress(release.id)
        }
    }
    post("$PRODUCT_RELEASES/{id}/dates") {
        if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
        val form = call.receiveParameters()
        val done = writing.withLock {
            val count = withContext(Dispatchers.IO) { store.releaseBook(trackers)?.let { book -> book.known.firstOrNull { "${it.id}" == call.parameters["id"] }?.let(book::count) } }
            count?.let { notice.set(moveDates(form, it)) }
        }
        if (done == null) call.respond(HttpStatusCode.NotFound) else call.seeOther(INSIGHTS_PAGE)
    }
    post("$PRODUCT_RELEASES/{id}/aside") {
        call.answer { form, _, release -> (form["aside"] == "yes").let { aside -> keep(release!!.copy(aside = aside), if (aside) "productRelease.setAside" else "productRelease.back") } }
    }
}

/** Whether the viewer of this call may make and change a product release (product R68). */
internal val ApplicationCall.writes: Boolean get() = viewer.let { it == null || Permission.WORK_ITEMS_WRITE in it.permissions }

/** Whether the viewer of this call may change the milestones of the trackers (product R68). */
private val ApplicationCall.manages: Boolean get() = viewer.let { it == null || Permission.PROJECT_MANAGE in it.permissions }

/** The value of the due date given by hand, in the form of the due dates (product R68). */
private const val BY_HAND = "hand"

/** The name of the field that holds the new due date of [which]: encoded, as the server leaves the "+" that a browser writes for a space in a name. */
private fun dueField(which: String) = "due-${which.encodeURLParameter()}"

/** The form that moves the due dates of a product release as its insight asks (product R68): that of each milestone, and the one given by hand; what HERMES cannot change is asked for (insights R10). */
private fun FlowContent.datesForm(late: LateRelease, count: ReleaseCount, trackers: List<Reached>) = section("card") {
    id = "dates"
    h2 { +message("productRelease.dates", late.title) }
    note {
        +message("insights.filled")
        +" "
        a(href = INSIGHTS_PAGE) { +message("insights.back") }
    }
    val asked = late.asked(trackers)
    val parts = count.milestones.associateBy { it.source!!.name to it.title }
    form(action = "${productReleaseAddress(count.release.id)}/dates", method = FormMethod.post) {
        fun row(which: String, name: String, due: Day, to: Day) = p {
            label {
                input(type = InputType.checkBox, name = "move") {
                    value = which
                    checked = true
                }
                +" ${message("productRelease.dates.one", name, "$due")}"
            }
            +" "
            input(type = InputType.date, name = dueField(which)) {
                value = "$to"
                // For the window of HERMES, whose engine shows a day as a text (desktop R10).
                placeholder = "YYYY-MM-DD"
                attributes["aria-label"] = message("productRelease.dates.new", name)
            }
        }
        if (late.dated == null) row(BY_HAND, message("productRelease.dates.hand", late.title), late.due, late.date!!)
        for (one in late.product!!.moves - asked.toSet()) row(parts.getValue(one.tracker to one.title).part.value(), "${one.title} · ${one.tracker}", one.due, one.to)
        p { button(type = ButtonType.submit) { +message("edit.save") } }
    }
    for (one in asked) p { +one.askText() }
}

/** The chip that says how a product release stands (product R67). */
private fun FlowOrPhrasingContent.state(line: ReleaseLine) {
    if (line.release.aside) chip(message("productRelease.aside"))
    else line.risk?.let { chip(message("readiness.risk.${it.name.lowercase()}"), tone(it)) } ?: chip(message("productRelease.inProgress"))
}

private fun percent(value: Int) = message("readiness.percent", "$value")
private fun doneOf(items: List<CountedItem>) = message("readiness.doneUnder", "${items.count { it.done }}", "${items.size}")
private fun growthText(growth: ReleaseGrowth?, unread: List<String>): String = growth?.percent?.takeIf { unread.isEmpty() }?.let { "+${percent(it)}" } ?: NO_VALUE

/** What keeps a product release from being counted whole, a sentence for each (product R67). */
internal fun ReleaseCount.lacksText(): List<String> = lacks.map { (name, lack) -> message("productRelease.lack.${lack.name.lowercase()}", name) } +
    parts.filter { it.state == PartState.KEPT_OUT || it.state == PartState.NO_TRACKER }.map { message("productRelease.state.${it.state.name.lowercase()}", it.named()) }

/** What the page of a product release shows under its title, on [today] (product R67). */
private fun FlowContent.releaseBody(dated: DatedRelease, dates: ProductDates, book: ReleaseBook, asked: Asked, insights: (FlowContent.() -> Unit)?, today: Day) = section("dashboard") {
    val line = dated.line
    val count = line.count
    val address = productReleaseAddress(line.release.id)
    val due = count.due
    p(SECONDARY) {
        state(line)
        +" · "
        if (due == null) +message("dashboard.due.none") else {
            +"${message("dashboard.due")} "
            span(MONO) { +"${due.date}" }
            +" · "
            +(due.from?.let { message("productRelease.due.latest", it.named()) } ?: message("productRelease.due.given"))
        }
        if (count.undated.isNotEmpty()) +" · ${message("productRelease.undated", count.undated.joinToString(", ") { it.named() })}"
    }
    if (!count.complete) p {
        chip(message("productRelease.incomplete"), "watch")
        +" ${count.lacksText().joinToString(" ")} ${message("productRelease.notRecorded")}"
    }
    section("card") {
        attributes["aria-label"] = message("dashboard.figures", line.release.name)
        productAnswer(dated, dates)
        note { +message("productRelease.kind.pace") }
        dl("figures") {
            figure(message("dashboard.figure.progress"), percent(count.progressPercent), count.byTracker.joinToString(" · ") { (one, items) -> "${one.name} ${message("dashboard.figure.done", "${items.count { it.done }}", "${items.size}", items.count { it.done && it.flow.open })}" })
            figure(message("dashboard.figure.remaining", count.remaining), "${count.remaining}", count.byTracker.joinToString(" · ") { (one, items) -> "${one.name} ${items.count { !it.done }}" })
            val growth = line.growth
            figure(
                message("productRelease.growth"), growthText(growth, line.unread),
                when {
                    growth == null -> message("productRelease.growth.unrecorded")
                    line.unread.isNotEmpty() -> message("productRelease.growth.unread", line.unread.joinToString(", "))
                    growth.initial == 0 -> message("productRelease.growth.none", "${growth.start}")
                    else -> message("productRelease.growth.since", growth.added, "${growth.start}", "${growth.initial}")
                },
            )
            productFigures(dated)
        }
        dated.corrected?.let {
            note { +message("dashboard.kind.corrected") }
            correctedFigures(dated.row, it, dated.learned!!.replayed!!.past, PRODUCT, dated.onTime, dated.percent)
        }
        productMethod(dated, dates)
    }
    trackerEnds(dated)
    insights?.invoke(this)
    byWhen(address, dated, asked)
    whatIf(address, dated, asked)
    productOrigin(dated, dates)
    partTable(count, book)
    val series = line.series
    burnup(line.release.name, burnupChart(series, today, due?.date, p50 = dated.row.forecastP50, p85 = dated.row.forecastP85), series.lastOrNull(), due?.date)
    val open = count.items.filter { it.flow.open }
    fold("open-items", message("productRelease.open", open.size), message("productRelease.open.holds")) {
        if (open.isEmpty()) return@fold empty(message("productRelease.open.none"))
        fun column(name: String, kind: Kind, rank: Int? = null, cell: FlowContent.(CountedItem) -> Unit) = Column(message(name), kind, rank, cell = cell)
        val columns = listOf(
            column("product.column.item", Kind.MAIN) { far(FarItem(it.item.webUrl, it.item.title, ref = it.ref), titled = true) },
            column("product.column.state", Kind.TEXT, 2) { +(it.flow.workflowState ?: NO_VALUE) },
            column("product.column.release", Kind.TEXT, 3) { +(it.item.milestone?.ifEmpty { null } ?: NO_VALUE) },
            column("backlog.column.assignee", Kind.TEXT, 2) { +(it.item.assignees.joinToString(", ").ifEmpty { NO_VALUE }) },
        )
        dataTable(columns, open, name = message("productRelease.open", open.size))
    }
}

/** What a product release is made of (product R67): each part, what it brings by itself, and how the parts add up to the total. */
private fun FlowContent.partTable(count: ReleaseCount, book: ReleaseBook) {
    fun column(name: String, kind: Kind, rank: Int? = null, cell: FlowContent.(CountedPart) -> Unit) = Column(message(name), kind, rank, cell = cell)
    val others = book.counts.filter { it.release.id != count.release.id }.flatMap { one -> one.release.parts.map { it.key to one.release } }.groupBy({ it.first }, { it.second })
    val columns = listOf(
        column("productRelease.column.part", Kind.MAIN) { part ->
            val parent = part.parent
            when {
                parent != null -> far(FarItem(parent.webUrl, parent.title, ref = ItemRef(part.source!!.name, parent.number)), titled = true)
                part.release != null -> span(MONO) { releasePageLink(part.title, part.source!!.name) }
                else -> span(MONO) { +(if (part.part.kind == PartKind.PARENT) "${part.tracker()}#${part.part.number} ${part.title}" else part.title) }
            }
            if (part.release?.open == false) under { +message("state.closed") }
            if (part.state != PartState.COUNTED) under { +message("productRelease.state.${part.state.name.lowercase()}", part.named()) }
            others[part.part.key]?.let { also ->
                under {
                    +"${message("productRelease.also")} "
                    releaseLinks(also)
                }
            }
        },
        column("backlog.column.tracker", Kind.KEY, 3) { span(MONO) { +it.tracker() } },
        column("productRelease.column.brings", Kind.TEXT, 2) { +(if (it.state == PartState.COUNTED) doneOf(it.items) else NO_VALUE) },
        column("milestones.dueDate", Kind.DATE, 2) { +(it.release?.dueDate?.toString() ?: NO_VALUE) },
    )
    dataTable(columns, count.parts, caption = message("productRelease.parts"), id = "parts")
    val sums = listOfNotNull(
        count.takeIf { it.repeated + it.givenWay > 0 }?.let { message("productRelease.sum", "${it.parts.sumOf { part -> part.items.size }}", it.repeated, it.givenWay, "${it.items.size}") },
        count.leftOut.takeIf { it > 0 }?.let { message("productRelease.leftOut", it) },
    )
    if (sums.isNotEmpty()) note { +sums.joinToString(" ") }
}

/** The names of the product [releases], each leading to its page. */
internal fun FlowOrPhrasingContent.releaseLinks(releases: List<ProductRelease>) = releases.forEachIndexed { index, one ->
    if (index > 0) +", "
    a(href = productReleaseAddress(one.id)) { +one.name }
}

/** The table "Releases of the product" (product R43, R44, R46): the [releases], by due date and by name, the finished ones folded under the others. */
internal fun FlowContent.productReleaseTable(releases: List<DatedRelease>) {
    fun column(name: String, kind: Kind, rank: Int? = null, cell: FlowContent.(ReleaseLine) -> Unit) = Column<DatedRelease>(message(name), kind, rank) { cell(it.line) }
    val columns = listOf(
        column("productRelease.column.name", Kind.MAIN) { a(href = productReleaseAddress(it.release.id)) { +it.release.name } },
        column("productRelease.column.trackers", Kind.TEXT, 5) { line -> span(MONO) { +(line.count.byTracker.map { (source, _) -> source.name } + line.count.parts.map { it.tracker() }).distinct().joinToString(", ") } },
        column("productRelease.column.state", Kind.STATE, 4) { state(it) },
        column("readiness.progress", Kind.PROGRESS, 2) { bar(it.count.progressPercent, percent(it.count.progressPercent), message("readiness.progress"), note = doneOf(it.count.items), state = it.risk?.let(::barState)) },
        column("readiness.remaining", Kind.NUMBER, 2) { +"${it.count.remaining}" },
        Column(message("productRelease.column.end"), Kind.TEXT) { productEnd(it) },
        column("productRelease.column.growth", Kind.NUMBER, 3) { +growthText(it.growth, it.unread) },
        column("milestones.dueDate", Kind.DATE, 2) { +(it.count.due?.date?.toString() ?: NO_VALUE) },
    )
    val order = compareBy<ReleaseLine>({ it.count.due == null }, { it.count.due?.date }, { it.release.name }, { it.release.id })
    releasesTable(columns, releases.sortedWith(compareBy(order) { it.line }), message("productRelease.table"), "product-releases", "productRelease.finished") { it.line.risk == Risk.DONE }
}

/** What "Product" shows of the releases (product R44, R68): those of the product, what HERMES proposes to join, and to who [writes] the forms that answer, make one, and take one back. */
internal fun FlowContent.productReleases(book: ReleaseBook, releases: List<DatedRelease>, writes: Boolean) {
    if (releases.isEmpty()) {
        h2 { +message("productRelease.table") }
        empty(message("productRelease.none"), id = "product-releases")
    } else {
        productReleaseTable(releases)
    }
    val proposals = book.proposals
    if (proposals.isNotEmpty()) {
        h2 { +message("productRelease.toConfirm") }
        fun column(name: String, kind: Kind, cell: FlowContent.(ReleaseProposal) -> Unit) = Column(message(name), kind, cell = cell)
        val columns = listOfNotNull(
            column("productRelease.column.together", Kind.MAIN) { one ->
                one.releases.forEachIndexed { index, release ->
                    if (index > 0) +", "
                    span(MONO) { releasePageLink(release.title, release.source.name) }
                    +" · ${release.source.name}"
                    if (!release.open) +" (${message("state.closed")})"
                }
                under { +message(if (one.version == null) "productRelease.sameTitle" else "productRelease.sameVersion") }
            },
            column("productRelease.column.answer", Kind.CONTROLS) { one ->
                form(action = PRODUCT_RELEASES, method = FormMethod.post, classes = "controls") {
                    for (part in one.parts) hiddenInput(name = "part") { value = part.value() }
                    fun answer(value: String, text: String) = button(type = ButtonType.submit, name = "answer") {
                        this.value = value
                        attributes["aria-label"] = "$text${colon()}${one.name}"
                        +text
                    }
                    answer("together", one.to?.let { message("productRelease.addTo", it.name) } ?: message("productRelease.join"))
                    answer("apart", message("productRelease.refuse"))
                }
            }.takeIf { writes },
        )
        dataTable(columns, proposals, name = message("productRelease.toConfirm"), id = "to-confirm")
    }
    if (!writes) return
    val past = book.past
    if (past.isNotEmpty()) fold("past-releases", message("productRelease.past", past.size), message("productRelease.past.holds")) { pastForm(past) }
    fold("new-product-release", message("productRelease.new"), message("productRelease.new.holds")) { releaseForm(PRODUCT_RELEASES, null, emptyList(), book) }
    if (book.aside.isNotEmpty()) fold("releases-aside", message("productRelease.asides", book.aside.size), message("productRelease.asides.holds")) {
        ul {
            for (one in book.aside) li {
                a(href = productReleaseAddress(one.id)) { +one.name }
                +" · ${book.count(one).parts.joinToString(", ") { it.named() }} "
                asideForm(one, aside = false)
            }
        }
    }
}

/** The form of the [past] releases of several trackers (product R68): a box for each, ticked when HERMES is sure of it. */
private fun FlowContent.pastForm(past: List<ReleaseProposal>) = form(action = PRODUCT_RELEASES, method = FormMethod.post) {
    hiddenInput(name = "answer") { value = "past" }
    note { +message("productRelease.past.note") }
    p {
        for (one in past) label {
            input(type = InputType.checkBox, name = "past") {
                value = one.value()
                checked = one.sure
            }
            +" ${if (one.oneTitle) "${one.name} · ${one.releases.joinToString(", ") { it.source.name }}" else one.releases.joinToString(", ") { "${it.title} · ${it.source.name}" }}"
        }
    }
    p { button(type = ButtonType.submit) { +message("productRelease.past.make") } }
}

private fun FlowContent.asideForm(release: ProductRelease, aside: Boolean) = form(action = "${productReleaseAddress(release.id)}/aside", method = FormMethod.post) {
    hiddenInput(name = "aside") { value = if (aside) "yes" else "no" }
    val text = message(if (aside) "productRelease.putAside" else "productRelease.takeBack")
    button(type = ButtonType.submit) {
        attributes["aria-label"] = "$text${colon()}${release.name}"
        +text
    }
}

/** What who may write does of a product [release] on its page (product R68), its form open on the due date that an insight [filled] in, which comes back to the insights. */
private fun FlowContent.changeForms(release: ProductRelease, count: ReleaseCount, book: ReleaseBook, filled: String?) {
    if (release.aside) return p { asideForm(release, aside = false) }
    fold("change", message("productRelease.change"), message("productRelease.change.holds"), open = filled != null) {
        val address = productReleaseAddress(release.id)
        if (filled == null) releaseForm(address, release, count.parts, book)
        else {
            note {
                +message("insights.filled")
                +" "
                a(href = INSIGHTS_PAGE) { +message("insights.back") }
            }
            releaseForm(address.fromInsights(), release.copy(dueDate = filled), count.parts, book)
        }
        note { +message("productRelease.aside.note") }
        asideForm(release, aside = true)
    }
}

/** The form of a product [release], or of a new one: its name, its due date and its [parts], ticked among the milestones of the product (product R68). */
private fun FlowContent.releaseForm(action: String, release: ProductRelease?, parts: List<CountedPart>, book: ReleaseBook) = form(action = action, method = FormMethod.post) {
    fun field(name: String, type: InputType, label: String, value: String, mandatory: Boolean = false, example: String? = null) = p {
        label {
            +"$label "
            input(type = type, name = name) {
                this.value = value
                required = mandatory
                example?.let { placeholder = it }
            }
        }
    }
    field("name", InputType.text, message("productRelease.column.name"), release?.name.orEmpty(), mandatory = true)
    // For the window of HERMES, whose engine shows a day as a text (desktop R10).
    field("dueDate", InputType.date, message("milestones.dueDate"), release?.dueDate.orEmpty(), example = "YYYY-MM-DD")
    note { +message("productRelease.due.note") }
    fun FlowContent.boxes(choices: List<Pair<ReleasePart, String>>, ticked: Boolean) = p {
        for ((part, text) in choices) label {
            input(type = InputType.checkBox, name = "part") {
                value = part.value()
                checked = ticked
            }
            +" $text"
        }
    }
    if (parts.isNotEmpty()) fieldSet {
        legend { +message("productRelease.parts") }
        boxes(parts.map { it.part to if (it.part.kind == PartKind.PARENT) "${it.tracker()}#${it.part.number} ${it.title}" else it.named() }, ticked = true)
    }
    val own = parts.map { it.part.key }.toSet()
    val (open, closed) = book.sources.filter { it.listed }.flatMap { it.releases }.filter { it.part.key !in own }.partition { it.open }
    fun said(releases: List<com.skohscripts.hermes.core.product.TrackerRelease>) = releases.map { it.part to "${it.title} · ${it.source.name}" }
    if (open.isNotEmpty()) fieldSet {
        legend { +message("productRelease.milestones") }
        boxes(said(open), ticked = false)
    }
    if (closed.isNotEmpty()) details {
        summary { +message("productRelease.milestones.closed", closed.size) }
        boxes(said(closed), ticked = false)
    }
    field("parents", InputType.text, message("productRelease.parents"), "", example = book.sources.filter { it.listed }.take(2).mapIndexed { index, one -> "${one.name}#${12 + index}" }.joinToString(", "))
    note { +message("productRelease.parents.note") }
    p { button(type = ButtonType.submit) { +message(if (release == null) "productRelease.make" else "edit.save") } }
}
