package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.backlog.StateDuration
import com.skohscripts.hermes.core.dependencies.BlockerStatus
import com.skohscripts.hermes.core.forecast.FORECAST_SEED
import com.skohscripts.hermes.core.forecast.FORECAST_TRIALS
import com.skohscripts.hermes.core.forecast.MIN_ACTIVE_WEEKS
import com.skohscripts.hermes.core.forecast.MIN_COST_SAMPLES
import com.skohscripts.hermes.core.forecast.Readiness
import com.skohscripts.hermes.core.forecast.StateCosts
import com.skohscripts.hermes.core.forecast.flowItems
import com.skohscripts.hermes.core.learning.ChanceWorth
import com.skohscripts.hermes.core.learning.CorrectedDates
import com.skohscripts.hermes.core.learning.Correction
import com.skohscripts.hermes.core.learning.ReleaseEnd
import com.skohscripts.hermes.core.learning.ReleaseFigure
import com.skohscripts.hermes.core.learning.Standing
import com.skohscripts.hermes.core.learning.WeekShare
import com.skohscripts.hermes.core.learning.correctedDates
import com.skohscripts.hermes.core.learning.figuresOf
import com.skohscripts.hermes.core.learning.releaseEnd
import com.skohscripts.hermes.core.product.CountedItem
import com.skohscripts.hermes.core.product.ItemRef
import com.skohscripts.hermes.core.product.FarItem
import com.skohscripts.hermes.core.product.PRODUCT
import com.skohscripts.hermes.core.product.ReleaseCount
import com.skohscripts.hermes.core.product.ReleaseEnds
import com.skohscripts.hermes.core.product.TrackerEnd
import com.skohscripts.hermes.core.product.TrackerPace
import com.skohscripts.hermes.core.product.Unheld
import com.skohscripts.hermes.core.product.Waiting
import com.skohscripts.hermes.core.product.partDates
import com.skohscripts.hermes.core.product.productCorrection
import com.skohscripts.hermes.core.product.readiness
import com.skohscripts.hermes.core.product.releaseEnds
import com.skohscripts.hermes.core.product.standing
import com.skohscripts.hermes.core.product.standings
import com.skohscripts.hermes.core.product.unheld
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.storage.LocalStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.html.DL
import kotlinx.html.FlowContent
import kotlinx.html.FlowOrPhrasingContent
import kotlinx.html.a
import kotlinx.html.details
import kotlinx.html.div
import kotlinx.html.p
import kotlinx.html.span
import kotlinx.html.strong
import kotlinx.html.summary

/** What the cache holds of a tracker for the dates of the product releases. */
private class Reading(val of: Reached, val items: List<WorkItem>, val milestones: List<Milestone>, val durations: List<StateDuration>, val historyRead: Boolean, val refreshedAt: String?)

/** What a tracker gives to the trials (product R33): its [pace], what its costs rest on, and the time it was read at. */
internal class Measured(val pace: TrackerPace, val costs: StateCosts?, val youngSince: LocalDate?, val refreshedAt: String?) {
    val activeWeeks: Int get() = pace.samples.count { it > 0 }
}

/**
 * The dates of the product releases on [today] (product R33 to R36), over the [trackers] of the product and their [items] of the
 * cache: each tracker is measured once for all of them. A [shared] page has nothing of the record (machine-learning R64).
 */
internal class ProductDates(store: LocalStore, trackers: List<Reached>, items: Map<Reached, List<WorkItem>>, waits: List<WaitingRow>, private val today: LocalDate, private val shared: Boolean) {
    private val readings = trackers.associate { one ->
        val delivery = one.profile.deliveryTracker
        one.name to Reading(
            one, items.getValue(one), store.milestones(delivery.apiUrl, delivery.project), store.stateDurations(delivery.apiUrl, delivery.project),
            store.historyReadAt(delivery.apiUrl, delivery.project) != null, store.refreshTime(delivery),
        )
    }
    private val waits = waits.associateBy { it.wait }
    private val paces = readings.mapValues { (_, one) -> lazy { TeamPace(one.of.profile, flowItems(one.items, one.of.profile.dependencies?.workflowStates.orEmpty()), today, one.durations) } }
    private val releases = readings.mapValues { (_, one) -> lazy { releases(one.of.profile, one.items, one.milestones, today, one.durations, one.historyRead) } }

    // The days off are a setting of the product, not of a tracker.
    private val holidays get() = paces.values.first().value.holidays

    fun measured(tracker: String): Measured = paces.getValue(tracker).value.let { Measured(TrackerPace(it.samples, it.costs?.costs), it.costs, it.youngSince, readings.getValue(tracker).refreshedAt) }

    /** The dates of the product release of [line], with what its address [asked]. */
    fun of(line: ReleaseLine, asked: Asked = Asked()): DatedRelease {
        val count = line.count
        val ends = releaseEnds(count, today, holidays) { measured(it.name).pace }
        val row = readiness(count, ends, line.risk, today)
        val learned = if (shared) null else learned(count)
        val correction = learned?.replayed?.takeIf { learned.project != null }?.let { productCorrection(count, it.past.readBy(PRODUCT), today) }
        val standings = if (correction == null) emptyMap() else standings(count, today) { readings.getValue(it.name).historyRead }
        val corrected = correction?.let { corrected(count, ends, row, standings, it) }
        return DatedRelease(line, ends, row, learned, corrected, asked, { now, other -> scenario(count, row, now, standings, correction, other) }) { cautious -> unheld(count, waits.keys.toList(), cautious, ::planned) }
    }

    /** What the past gives to the product release of [count], once every tracker of it is in the record (product R35). */
    private fun learned(count: ReleaseCount): Learned {
        val records = count.byTracker.map { (source) -> readings.getValue(source.name).of.record }
        val projects = records.map { it?.project }
        // The product waits for a history as soon as one of these trackers does.
        val replayed = records.map { it?.past }.let { all -> all.firstOrNull()?.takeIf { null !in all } }?.let { Replayed(it.ofProduct, if (projects.any(it.waits::contains)) setOf(PRODUCT) else emptySet(), it.names) }
        return Learned(PRODUCT.takeIf { projects.isNotEmpty() && null !in projects }, replayed, ofProduct = true)
    }

    /** The corrected dates of the product release of [count], where each tracker is [standings] so, by its [correction]: none comes before that of a tracker where work remains (product R35). */
    private fun corrected(count: ReleaseCount, ends: ReleaseEnds, row: Readiness, standings: Map<String, Standing>, correction: Correction): CorrectedDates? {
        val parts = ends.remains.mapNotNull { work ->
            val record = readings.getValue(work.name).of.record
            record?.past?.let { partDates(count, it.past, record.project ?: return@mapNotNull null, standings.getValue(work.name), work.from, today, holidays) }
        }
        return correctedDates(row, standing(standings), correction, holidays, parts)
    }

    /** What the address [asked] makes of the release (machine-learning R49), at the same paces and with the same [correction]. */
    private fun scenario(count: ReleaseCount, row: Readiness, now: ReleaseEnd, standings: Map<String, Standing>, correction: Correction?, asked: Asked): Scenario? {
        val (out, kept) = count.items.partition { !it.done && asked.takesOut("${it.ref}") }
        val other = asked.otherDue(row)
        if (asked.badDue || out.isEmpty() && other == null) return null
        val due = other ?: row.dueDate
        val ends = releaseEnds(count, today, holidays, kept, due) { measured(it.name).pace }
        val then = readiness(count, ends, row.risk, today, kept, due)
        val left = kept.filterNot { it.done }.groupingBy { it.source.name }.eachCount()
        // Its age and what it finished stay those of today: a change only takes work out.
        val lighter = standings.mapValues { (tracker, one) -> one.copy(open = left[tracker] ?: 0) }
        return Scenario(out.size, other, then, releaseEnd(then, correction?.let { corrected(count, ends, then, lighter, it) }, now.kind))
    }

    /** The day that the blocker of a [wait] is planned on (product R36): the cautious date that the page of its release gives first, else its due date, else that of its release. */
    private fun planned(wait: Waiting): LocalDate? {
        val item = waits.getValue(wait).blocker ?: return null
        val name = wait.blocker.ref!!.tracker
        val of = readings.getValue(name).of
        val cautious = if (item.milestone == null || Part.RELEASES !in of.profile.deliveryTracker.parts) null else {
            val releases = releases.getValue(name).value
            val learned = if (shared) null else Learned(of.record?.project, of.record?.past)
            releases.rows.firstOrNull { it.release == item.milestone }?.let { releaseEnd(it, learned?.corrected(releases, it))?.cautious }
        }
        val release = readings.getValue(name).milestones.firstOrNull { it.title == item.milestone }
        return cautious ?: listOfNotNull(item.dueDate, release?.dueDate ?: item.milestoneDueDate).firstNotNullOfOrNull { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }
    }
}

/** The dates of the product releases (product R33 to R36) for a page of [viewer]: [items] are those of the cache, and [waits] the waits of the product when the page has read them. */
internal suspend fun LocalStore.productDates(trackers: List<Reached>, items: Map<Reached, List<WorkItem>>, today: LocalDate, viewer: Viewer?, waits: List<WaitingRow>? = null): ProductDates = withContext(Dispatchers.IO) {
    ProductDates(this@productDates, trackers, items, waits ?: waitingRows(trackers, items, this@productDates, java.time.LocalDate.parse("$today")), today, viewer?.shared == true)
}

/** The product releases of [lines] with their dates, for the table of a page: as [productDates] gives them, and nothing is read without a line. */
internal suspend fun LocalStore.datedReleases(trackers: List<Reached>, items: Map<Reached, List<WorkItem>>, lines: List<ReleaseLine>, today: LocalDate, viewer: Viewer?, waits: List<WaitingRow>? = null): List<DatedRelease> {
    if (lines.isEmpty()) return emptyList()
    val dates = productDates(trackers, items, today, viewer, waits)
    // The forecast is computed off the request thread (forecast § Non-functional requirements).
    return withContext(Dispatchers.Default) { lines.map { dates.of(it) } }
}

/**
 * A product release with its dates (product R33 to R36): the [ends] of its trackers, its [row], what is [learned] of the past,
 * `null` on a shared page, and its [corrected] dates.
 */
internal class DatedRelease(
    val line: ReleaseLine, val ends: ReleaseEnds, override val row: Readiness, val learned: Learned?, override val corrected: CorrectedDates?, asked: Asked, private val change: (ReleaseEnd, Asked) -> Scenario?, unheld: (LocalDate?) -> List<Unheld>,
) : Questioned {
    override val weeks: List<WeekShare> = corrected?.weeks(row).orEmpty()
    override val dayWorth: ChanceWorth? = corrected?.let { dates -> asked.day?.let { learned!!.replayed!!.past.worth(PRODUCT, dates, it) } }
    override val end: ReleaseEnd? = releaseEnd(row, corrected)
    override val scenario: Scenario? = scenario(asked)

    /** What the release becomes under another change than that of the page (insights K4). */
    fun scenario(asked: Asked): Scenario? = end?.let { change(it, asked) }

    override val left: List<Remaining> get() = line.count.items.filterNot { it.done }.sortedWith(compareBy({ it.source.workflowStates.indexOf(it.flow.workflowState) }, { it.source.name }, { it.item.number }))
        .map { Remaining(it.item, it.flow.workflowState, it.ref, "${it.ref}") }
    override val ofProduct: Boolean get() = true

    /** The first dates of the page: those of the whole, else those of the other trackers, at the earliest (product R34). */
    val median: LocalDate? = if (end != null) end.median else ends.forecast?.p50
    val cautious: LocalDate? = if (end != null) end.cautious else ends.forecast?.p85

    /** What keeps the cautious date from holding (product R36). */
    val unheld: List<Unheld> = unheld(cautious)

    /** Whether a blocker of another tracker is planned after the cautious date, then after the due date too: the dates, then the chance, are the best case (product R36). */
    private val waits: Boolean = this.unheld.any { it.planned != null }
    val missesDue: Boolean = row.dueDate?.let { due -> this.unheld.any { one -> one.planned?.let { it > due } == true } } == true
    val onTime: String get() = message(if (waits) "productRelease.earliest" else "readiness.onTime")

    /** The message that writes the chance to hold the due date. */
    val percent: String get() = if (missesDue) "productRelease.atMost" else "readiness.percent"

    /** The tracker that ends last in more than half of the trials (product R33), as its rounded share says. */
    val decides: TrackerEnd? get() = ends.forecast?.takeIf { ends.whole }?.trackers?.firstOrNull { it.last > 50 }
}

private fun percent(value: Int) = message("readiness.percent", "$value")

/** What a release is without, and why (product R34): "lib: never read". */
private fun ReleaseEnds.withoutText(): String {
    val weeks = remains.firstOrNull()?.samples?.size ?: 0
    return without.joinToString("; ") { (name, why) -> "$name${colon()}${message("productRelease.without.${why.name.lowercase()}", "$weeks")}" }
}

/** Stands in a message for what the page writes itself: a link, or a name in bold. */
private const val MARK = "\t"

/** Writes [text] with what the [marks] write, one after the other, in place of each [MARK]. */
private fun FlowOrPhrasingContent.marked(text: String, marks: List<FlowOrPhrasingContent.() -> Unit>) = text.split(MARK).forEachIndexed { index, piece ->
    if (index > 0) marks[index - 1](this)
    +piece
}

/** What the page of a product release says first (product R33, R34, R67), the trackers it names in bold. */
private fun FlowContent.answer(dated: DatedRelease) = p("answer") {
    val ends = dated.ends
    val (median, cautious) = dated.median to dated.cautious
    val forecast = ends.forecast
    if (ends.without.isNotEmpty()) {
        val without = ends.withoutText()
        +when {
            forecast == null -> message("productRelease.answer.without", without)
            median == null -> message("productRelease.answer.earliest.far", without)
            cautious == null -> message("productRelease.answer.earliest.half", "$median", without)
            else -> message("productRelease.answer.earliest", "$median", "$cautious", without)
        }
        return@p
    }
    if (forecast == null) return@p +message(if (dated.row.total == 0) "dashboard.answer.empty" else "dashboard.answer.done")
    val last = forecast.trackers.sortedByDescending { it.last }
    val who = when {
        last.size == 1 -> message("productRelease.answer.only", MARK)
        dated.decides != null -> message("productRelease.answer.decides", MARK, "${last[0].last}")
        else -> message("productRelease.answer.open", MARK, "${last[0].last}", MARK, "${last[1].last}")
    }
    val dates = when {
        median == null -> message("productRelease.answer.far", who)
        cautious == null -> message("productRelease.answer.half", "$median", who)
        else -> message("productRelease.answer.dates", "$median", "$cautious", who)
    }
    marked(dates, last.map { one -> { strong { +one.work.name } } })
    dated.end?.let { if (dated.missesDue && it.chance != null) message("productRelease.answer.atMost", "${it.chance}", "${dated.row.dueDate}") else heldText(dated.row, it) }?.let { +" $it" }
}

/** So many work items that wait are given on the page of a product release (product R36). */
private const val UNHELD_SHOWN = 3

private fun FlowContent.unheldLines(unheld: List<Unheld>, due: LocalDate?) {
    for (one in unheld.take(UNHELD_SHOWN)) p {
        val wait = one.wait
        val text = when {
            one.planned != null -> message(if (due != null && one.planned!! > due) "productRelease.unheld.due" else "productRelease.unheld", MARK, MARK, "${one.planned}")
            wait.blocker.status == BlockerStatus.UNREAD -> message("productRelease.unheld.unread", MARK, MARK)
            else -> message("productRelease.unheld.undated", MARK, MARK)
        }
        marked(text, listOf({ far(FarItem(wait.item.webUrl, wait.item.title, ref = ItemRef(wait.tracker, wait.item.number)), titled = true) }, { far(wait.blocker, titled = true) }))
    }
    val more = unheld.size - UNHELD_SHOWN
    if (more > 0) p { a(href = "/product#waiting") { +message("productRelease.unheld.more", more) } }
    if (unheld.any { it.planned != null }) p(SECONDARY) { +message("productRelease.unheld.best") }
}

/** The first lines of the card of a product release (product R67): the answer, what keeps its date from holding, and the trackers whose pace says little. */
internal fun FlowContent.productAnswer(dated: DatedRelease, dates: ProductDates) {
    answer(dated)
    unheldLines(dated.unheld, dated.row.dueDate)
    for (one in dated.ends.forecast?.trackers.orEmpty()) {
        val measured = dates.measured(one.work.name)
        if (measured.activeWeeks < MIN_ACTIVE_WEEKS) p(SECONDARY) { +message("productRelease.unreliable", one.work.name, "$MIN_ACTIVE_WEEKS", "${measured.pace.samples.size}") }
    }
}

/** The dates of the trials among the figures of the card (product R67), "at the earliest" when a tracker has none (R34). */
internal fun DL.productFigures(dated: DatedRelease) {
    val forecast = dated.ends.forecast ?: return
    for ((name, date) in listOf("whatIf.median" to forecast.p50, "dashboard.figure.cautious" to forecast.p85)) {
        if (dated.ends.whole || date == null) dateFigure(name, dated.row, date, message("corrected.far"), dated.onTime) else figure(message(name), "$date", message("productRelease.earliest"))
    }
    forecast.chance?.let { figure(message("dashboard.figure.chance", "${dated.row.dueDate}"), message(dated.percent, "$it")) }
}

/** Under the figures of the card (product R67): what the correction rests on, the dates by chance, how a work item counts, and, folded, how the trials are drawn. */
internal fun FlowContent.productMethod(dated: DatedRelease, dates: ProductDates) = div("method $SECONDARY") {
    dated.learned?.sentence(dated.corrected?.correction, dated.row.forecastP50 != null)?.let { p { +it } }
    doneBy(dated.row)
    p { +message("productRelease.method") }
    val trackers = dated.ends.remains.map { it.name to dates.measured(it.name) }
    if (trackers.isNotEmpty()) details {
        summary { +message("dashboard.method") }
        p { +message("productRelease.trials", "$FORECAST_TRIALS", "$FORECAST_SEED") }
        for ((name, one) in trackers) p { +listOfNotNull("$name${colon()}${message("origin.data.weeks", "${one.pace.samples.size}", "${one.activeWeeks}")}", one.youngSince?.let(::youngText)).joinToString(" ") }
        for ((source, those) in trackers.filter { it.second.costs != null }.groupBy { it.second.costs!!.source }) {
            p { +"${those.joinToString(", ") { it.first }}${colon()}${message("readiness.costs.${source.name.lowercase()}", "$MIN_COST_SAMPLES")}" }
        }
    }
}

/** The table "Each tracker at its own pace" (product R33, R67): what remains in each, its dates, and how often it ends last. */
internal fun FlowContent.trackerEnds(dated: DatedRelease) {
    class Row(val name: String, val items: List<CountedItem>, val end: TrackerEnd?)
    val ends = dated.ends
    val rows = dated.line.count.byTracker.map { (source, items) -> Row(source.name, items.filterNot { it.done }, ends.forecast?.trackers?.firstOrNull { it.work.name == source.name }) }
    if (rows.isEmpty()) return
    fun column(name: String, kind: Kind, rank: Int? = null, cell: FlowContent.(Row) -> Unit) = Column(message(name), kind, rank, cell = cell)
    val columns = listOf(
        column("backlog.column.tracker", Kind.MAIN) { row ->
            span(MONO) { +row.name }
            if (row.items.isEmpty()) under { +message("productRelease.nothingLeft") }
            else if (row.end == null) under { +message("productRelease.without.no_sample", "${ends.remains.first().samples.size}") }
        },
        column("readiness.remaining", Kind.NUMBER, 2) { +"${it.items.size}" },
        column("productRelease.column.median", Kind.DATE, 2) { +(it.end?.let { end -> correctedDate(end.p50) } ?: NO_VALUE) },
        column("readiness.cautiousDate", Kind.DATE) { +(it.end?.let { end -> correctedDate(end.p85) } ?: NO_VALUE) },
        // Without a date of the whole, none is known to end last (product R34).
        column("productRelease.column.last", Kind.NUMBER) { +(it.end?.takeIf { ends.whole }?.let { end -> percent(end.last) } ?: NO_VALUE) },
    )
    dataTable(columns, rows, caption = message("productRelease.trackers"), id = "trackers")
}

/** The panel "Where this comes from" of a product release (product R42), with a line for each tracker where work remains; nothing on a shared page. */
internal fun FlowContent.productOrigin(dated: DatedRelease, dates: ProductDates) {
    val learned = dated.learned ?: return
    val ends = dated.ends
    val lines = ends.remains.map { work ->
        val one = dates.measured(work.name)
        val remaining = dated.line.count.items.count { !it.done && it.source.name == work.name }
        val perWeek = one.pace.samples.sum().toDouble() / one.pace.samples.size
        val pace = decimal(perWeek, if (perWeek < 1) 2 else 1)
        val said = message("origin.data.tracker", work.name, remaining, one.refreshedAt ?: message("refresh.never"), pace, "${one.activeWeeks}", "${one.pace.samples.size}")
        val end = ends.forecast?.takeIf { ends.whole }?.trackers?.firstOrNull { it.work.name == work.name }
        listOfNotNull(said, end?.let { message("origin.data.last", "${it.last}") }).joinToString(" ")
    }
    // The dates at the earliest come from the same trials.
    val figures = figuresOf(dated.row, dated.corrected).ifEmpty { listOfNotNull(ReleaseFigure.FORECAST.takeIf { ends.forecast?.p50 != null }) }
    originPanel(null, learned, figures, dated.corrected?.correction, dated.corrected?.let { dated.row to it }, byTracker = lines)
}

/** The probable end of a product release in a table (product R44): its median date, then the cautious one, who decides or what is missing, and whether the date holds. */
internal fun FlowContent.productEnd(dated: DatedRelease) {
    val ends = dated.ends
    val median = dated.median
    span(MONO) { +if (ends.forecast == null) NO_VALUE else correctedDate(median) }
    if (!ends.whole && median != null) under { +message("productRelease.earliest") }
    dated.cautious?.let { under { +message("productRelease.cautious", "$it") } }
    dated.decides?.takeIf { ends.remains.size > 1 }?.let { under { +message("productRelease.decides", it.work.name, "${it.last}") } }
    if (ends.without.isNotEmpty()) under { +message("productRelease.withoutThat", ends.withoutText()) }
    if (dated.unheld.any { it.planned != null }) under { chip(message("productRelease.unheld.chip"), "watch") }
}
