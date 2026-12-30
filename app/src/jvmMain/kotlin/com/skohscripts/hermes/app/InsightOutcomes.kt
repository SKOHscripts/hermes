package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.insights.Came
import com.skohscripts.hermes.core.insights.Insight
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.insights.InsightAnswer
import com.skohscripts.hermes.core.insights.InsightItem
import com.skohscripts.hermes.core.insights.InsightKind
import com.skohscripts.hermes.core.insights.InsightOutcome
import com.skohscripts.hermes.core.insights.OutcomeRead
import com.skohscripts.hermes.core.insights.OutcomeRelease
import com.skohscripts.hermes.core.insights.ReleaseRead
import com.skohscripts.hermes.core.insights.Way
import com.skohscripts.hermes.core.insights.tally
import com.skohscripts.hermes.storage.LocalStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.html.FlowContent
import kotlinx.html.dd
import kotlinx.html.dl
import kotlinx.html.div
import kotlinx.html.dt
import kotlinx.html.p

/** The outcomes that the page tells one by one (insights R13). */
private const val TOLD = 10

/**
 * What came of the [insights] that a person answered (insights R13): what each one said is kept in [store] with its answer, then those without an end are read in the background, on
 * what [read] gives of the work items, and the chances that the signs gave the releases.
 */
internal class Outcomes(private val insights: Insights, private val product: List<Reached>, private val store: LocalStore, private val read: suspend () -> ItemsRead) {
    private var last: List<Any?>? = null

    /** Keeps what [one] [said] on the day of its [answer]. */
    fun keep(one: Pointed, answer: InsightAnswer, said: String) {
        val insight = one.insight
        fun named(items: Collection<InsightItem>) = items.map { "${insights.at(it.ref.tracker)}#${it.ref.number}" }
        val release = insight.release
        val others = release?.left?.map { "${insights.at(it.tracker)}#${it.number}" } ?: named(insight.others)
        store.keepOutcome(
            InsightOutcome(
                insight.fact, one.subject, answer, "${insights.today()}", said, named(insight.about), if (insight.isListed) emptyList() else others,
                release?.let { late -> OutcomeRelease(late.title, "${late.due}", if (late.product == null) insights.at(late.tracker) else null, late.product?.id) },
                insight.trend?.byTracker?.keys.orEmpty().map(insights::at), insight.trend?.subject?.key,
            ),
        )
    }

    /** What is counted over so many work items that its subject names it: only those of a K6 are read again one by one. */
    private val Insight.isListed: Boolean get() = trend != null && fact.kind != InsightKind.K6

    /** Reads what came of those without an end, when the cache, the day, the signs or one of them has changed. */
    suspend fun follow() {
        val open = withContext(Dispatchers.IO) { store.outcomes() }.filter { it.end == null }.ifEmpty { return }
        val signed = insights.signs.now().first
        val asked = listOf(store.changes, insights.today(), signed) + open
        if (asked == last) return
        val read = read()
        val day = LocalDate.parse("${insights.today()}")
        // One that was taken in "To do" from another tracker has left what is read once it is closed (work-queues R43), which may be what was hoped for.
        val closed = withContext(Dispatchers.IO) {
            (product - insights.trackers.toSet()).filter { of -> open.any { one -> (one.about + one.others).any { it.startsWith("${insights.at(of.name)}#") } } }
                .flatMap { of -> store.workItemsOf(of).filter { it.state == WorkItemState.CLOSED }.map { InsightItem(of.ref(it.number), it) } }
        }
        val known = (read.all + closed).associateBy { "${insights.at(it.ref.tracker)}#${it.ref.number}" }
        val readOn = withContext(Dispatchers.IO) { insights.trackers.associate { insights.at(it.name) to store.readOn(it) } }
        for (one in open) {
            // What is counted by day is not whole until its trackers are read after the last one.
            if (day > one.until && one.trackers.mapNotNull(readOn::get).any { it <= one.until }) continue
            val (about, others) = one.about.mapNotNull(known::get) to one.others.mapNotNull(known::get)
            val now = OutcomeRead(
                day, about, others, linked = read.unread.keys.none { of -> (about + others).any { it.ref.tracker == of.name } },
                release = one.release?.let { release(it, read, signed) }, all = read.items.filterKeys { insights.at(it.name) in one.trackers }.values.flatten(),
            )
            val next = withContext(Dispatchers.Default) { one.read(now) }
            if (next != one) withContext(Dispatchers.IO) { store.saveOutcome(next) }
        }
        last = asked
    }

    /** The release [of] an outcome as it is [read] now, `null` when it is not found, or not counted whole. */
    private suspend fun release(of: OutcomeRelease, read: ItemsRead, signed: Signed?): ReleaseRead? = withContext(Dispatchers.IO) {
        val id = of.product
        if (id != null) {
            val count = store.keptReleases(product, read.cached)?.counts?.firstOrNull { it.release.id == id && it.complete } ?: return@withContext null
            val refs = count.items.map { it.ref }.toSet()
            return@withContext ReleaseRead(count.due?.date, read.items.values.flatten().filter { it.ref in refs }, chance = signed?.productChances?.get(id))
        }
        val (one, items) = read.items.entries.firstOrNull { insights.at(it.key.name) == of.tracker } ?: return@withContext null
        val inIt = items.filter { it.item.milestone == of.title }
        val milestone = one.profile.deliveryTracker.let { store.milestones(it.apiUrl, it.project) }.firstOrNull { it.title == of.title }
        if (milestone == null && inIt.isEmpty()) return@withContext null
        val due = milestone?.dueDate ?: inIt.firstNotNullOfOrNull { it.item.milestoneDueDate }
        ReleaseRead(due?.let { LocalDate.parse(it.take(DAY_LENGTH)) }, inIt, closed = milestone?.open == false, chance = signed?.chances?.get(one.name to of.title))
    }
}

/** What came of the suggestions (insights R13): how often what was hoped for came, by kind, then the last [outcomes] one by one, the last first. */
internal fun FlowContent.cameOfIt(outcomes: List<InsightOutcome>) {
    if (outcomes.isEmpty()) return
    fold("insights-outcomes", message("outcomes.heading"), message("outcomes.holds"), open = outcomes.any { it.end != null }) {
        val counted = InsightKind.entries.map { it to tally(outcomes, it) }.filter { it.second.isNotEmpty() }
        if (counted.isNotEmpty()) {
            dl("card features") {
                val list = this
                for ((kind, ways) in counted) div {
                    list.dt { +message("insight.$kind") }
                    list.dd {
                        +message("outcome.hoped.$kind")
                        under {
                            +Way.entries.mapNotNull { way ->
                                val (hoped, cases) = ways[way] ?: return@mapNotNull null
                                val later = if (way == Way.FOLLOWED) outcomes.count { it.kind == kind && it.way == way && it.end?.came == Came.AS_HOPED && it.change?.due != null } else 0
                                message("outcome.count.$way", hoped, cases) + (if (later > 0) ", " + message("outcome.count.later", later) else "") + "."
                            }.joinToString(" ")
                        }
                    }
                }
            }
            note { +message("outcomes.note") }
        }
        dl("card features") {
            val list = this
            for (one in outcomes.takeLast(TOLD).asReversed()) div {
                list.dt { +"${one.day} · ${message("insight.${one.kind}")}" }
                list.dd {
                    +one.said
                    p { +listOf(one.done(), one.since()).joinToString(" ") }
                }
            }
        }
    }
}

/** What was done of the suggestion: how it was answered, then the change that the tracker showed. */
private fun InsightOutcome.done(): String {
    val answered = when {
        answer != InsightAnswer.APPLIED -> message("outcome.aside", message("insights.$answer"))
        change == null -> message(if (trackers.isEmpty() || kind == InsightKind.K6) "outcome.form" else "outcome.list")
        else -> null
    }
    val seen = change?.let { change ->
        val due = change.due
        val moved = when {
            release == null -> message(if (kind == InsightKind.K6) "outcome.seen.K6" else "outcome.seen", change.day, change.items)
            due == null -> message("outcome.seen.left", change.day, change.items)
            change.items == 0 -> message("outcome.seen.due", change.day, due)
            else -> message("outcome.seen.both", change.day, change.items, due)
        }
        listOfNotNull(moved, change.chance?.let { message("outcome.seen.chance", "$it") }).joinToString(" ")
    }
    return listOfNotNull(answered, seen).joinToString(" ")
}

/** What happened since, or the day after which HERMES will say it. */
private fun InsightOutcome.since(): String {
    val end = end ?: return message("outcome.pending", "$until")
    if (end.came != Came.AS_HOPED && end.came != Came.OTHERWISE) return message("outcome.${end.came}")
    val what = when (kind) {
        InsightKind.K1, InsightKind.K2 -> "waited"
        InsightKind.K4 -> if (end.came == Came.AS_HOPED) "K4" else "K4.late"
        else -> "$kind"
    }
    val said = message("outcome.since.$what", end.count, end.of, "${end.on}", "$until", end.usual?.let(::decimal).orEmpty())
    return if (counts) said + " " + message("outcome.${end.came}") else said
}
