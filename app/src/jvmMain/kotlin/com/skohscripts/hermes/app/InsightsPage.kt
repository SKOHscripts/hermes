package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.backlog.BacklogFilter
import com.skohscripts.hermes.core.dependencies.declaredBlockers
import com.skohscripts.hermes.core.dependencies.sectionFormat
import com.skohscripts.hermes.core.insights.ANSWERS_READ
import com.skohscripts.hermes.core.insights.Answered
import com.skohscripts.hermes.core.insights.DateMove
import com.skohscripts.hermes.core.insights.Drop
import com.skohscripts.hermes.core.insights.Effect
import com.skohscripts.hermes.core.insights.Fact
import com.skohscripts.hermes.core.insights.Growth
import com.skohscripts.hermes.core.insights.Insight
import com.skohscripts.hermes.core.insights.InsightAnswer
import com.skohscripts.hermes.core.insights.InsightItem
import com.skohscripts.hermes.core.insights.InsightKind
import com.skohscripts.hermes.core.insights.InsightOutcome
import com.skohscripts.hermes.core.insights.LATER_DAYS
import com.skohscripts.hermes.core.insights.LateRelease
import com.skohscripts.hermes.core.insights.LinksUnread
import com.skohscripts.hermes.core.insights.NeverDone
import com.skohscripts.hermes.core.insights.Reliability
import com.skohscripts.hermes.core.insights.Rise
import com.skohscripts.hermes.core.insights.SIGN_ITEMS
import com.skohscripts.hermes.core.insights.Slow
import com.skohscripts.hermes.core.insights.Trend
import com.skohscripts.hermes.core.insights.namesSubjects
import com.skohscripts.hermes.core.insights.publicWorth
import com.skohscripts.hermes.core.insights.putsAside
import com.skohscripts.hermes.core.insights.rarelyFollowed
import com.skohscripts.hermes.core.profile.DeliveryTrackerSettings
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.core.writes
import com.skohscripts.hermes.providers.requestLink
import com.skohscripts.hermes.providers.workItemLink
import com.skohscripts.hermes.storage.LocalStore
import io.ktor.http.HttpStatusCode
import io.ktor.http.formUrlEncode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.html.respondHtml
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.html.ButtonType
import kotlinx.html.FORM
import kotlinx.html.FlowContent
import kotlinx.html.FlowOrPhrasingContent
import kotlinx.html.FormMethod
import kotlinx.html.InputType
import kotlinx.html.MAIN
import kotlinx.html.a
import kotlinx.html.button
import kotlinx.html.dd
import kotlinx.html.details
import kotlinx.html.div
import kotlinx.html.dl
import kotlinx.html.dt
import kotlinx.html.form
import kotlinx.html.h2
import kotlinx.html.id
import kotlinx.html.input
import kotlinx.html.label
import kotlinx.html.li
import kotlinx.html.p
import kotlinx.html.section
import kotlinx.html.span
import kotlinx.html.strong
import kotlinx.html.summary
import kotlinx.html.ul
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** The page "What HERMES sees" (insights R1), to which the forms that it opens come back. */
internal const val INSIGHTS_PAGE = "/insights"

/** The value of `from` in the address of a form that an insight opens, whose `fill-<field>` HERMES filled in (insights § Interfaces). */
internal const val FROM_INSIGHTS = "insights"

/** This address, whose page comes back to the insights once its form is sent (insights R10). */
internal fun String.fromInsights(): String = this + (if ('?' in this) "&" else "?") + "from=$FROM_INSIGHTS"

/** The work items that an insight names in its panel (insights R2) and in one sentence, before the number of the others. */
private const val LISTED = 20
private const val NAMED = 5

/** The work items that a button ticks at most: they stand in an address, which the server reads up to 8 KB. */
private const val TICKED = 50

/** The longest reason kept with an answer (insights R11). */
private const val REASON_LENGTH = 500

private const val DAYS_IN_WEEK = 7

/** The insights that the weekly report proposes (insights R3). */
private const val PROPOSED = 3

/** Where an argument goes in a sentence that waits for it. */
private val PLACE = Regex("""\{(\d+)\}""")

/**
 * A button of an insight (insights § What each button opens): what it says, the work item whose form it opens, or [at] which page it
 * opens that of a release, and the fields that HERMES fills in there; `null` when that cannot be changed so. The address of a [list] of work items
 * to look at is what it opens without a form, or in its place.
 */
private class Act(val label: String, val item: InsightItem?, val fill: List<Pair<String, String>>?, val at: FormPage? = null, val list: String? = null)

/** The page of the tracker [of], at that [address], that holds a form about a release, in its element [id], and the right that it [needs]; that of a release of the product writes in no tracker. */
private class FormPage(val of: Reached?, val address: String, val id: String, val needs: Permission)

/** The kinds whose suggestion only those who work in a tracker can follow (insights R15). */
private val asksTheTeam = setOf(InsightKind.K4, InsightKind.K5, InsightKind.K6, InsightKind.K8)

/** What the page says to [viewer] on that [day] (insights R1): what is [found], what was answered to it, and what the trackers gave last. */
private class Sight(
    val insights: Insights,
    val found: Found,
    val viewer: Viewer?,
    val day: LocalDate,
    answers: List<Answered>,
    /** The time that each tracker was read at, by its name; one that never was has none. */
    private val readAt: Map<String?, Instant>,
    /** The open releases of each tracker. */
    private val releases: Map<String?, List<Milestone>>,
) {
    /** The facts come from the page of the work items: who may not read it gets their number (R14). */
    val mayRead: Boolean = viewer.mayRead("/work-items")
    val mayAnswer: Boolean = viewer == null || Permission.WORK_ITEMS_WRITE in viewer.permissions

    /** The kinds rarely followed here, each with how many of its last answers applied it (R12). */
    val rare: Map<InsightKind, Int> = insights.kinds.mapNotNull { kind -> rarelyFollowed(kind, answers)?.let { kind to it } }.toMap()

    /** The insights put aside, each with the answer that did it (R11). */
    val aside: List<Pair<Pointed, Answered>> = answers.associateBy { it.kind to it.subject }.let { given ->
        found.insights.mapNotNull { one -> given[one.kind to one.subject]?.takeIf { it.putsAside(one.insight.figure, "$day") }?.let { one to it } }
    }
    private val inSight = found.insights - aside.map { it.first }.toSet()
    val shown: List<Pointed> = inSight.filter { it.kind !in rare }

    fun ofRare(kind: InsightKind): List<Pointed> = inSight.filter { it.kind == kind }

    /** The trackers where [kind] could not be checked, `null` for the whole product, each with the reason (R17); what predicts is not until the signs are drawn. */
    fun unchecked(kind: InsightKind): List<Pair<Reached?, Enum<*>>> = when {
        kind.needsLinks -> found.unread.toList()
        kind == InsightKind.K10 -> found.signed?.noPace?.toList() ?: listOf(null to SignUnread.COMPUTING)
        kind in publicWorth -> (insights.trackers - leftOut(kind)).takeIf { it.isNotEmpty() }?.let { read ->
            if (kind.needsSubjects && read.none { it.profile.namesSubjects() }) SignUnread.NO_SUBJECT else if (read.sumOf { found.read[it] ?: 0 } < SIGN_ITEMS) SignUnread.YOUNG else if (found.signed == null) SignUnread.COMPUTING else if (kind in found.signed.tooShort) SignUnread.TOO_SHORT else null
        }.let { why -> listOfNotNull(why?.let { null to it }) }
        kind.predicts -> (insights.signs.trackers - leftOut(kind)).mapNotNull { one -> (if (one.record?.project == null) SignUnread.NOT_RECORDED else if (found.signed == null) SignUnread.READING else found.signed.unread[one])?.let { one to it } } +
            listOfNotNull(found.signed?.unread?.get(null)?.let { null to it })
        else -> emptyList()
    } + leftOut(kind).map { it to SignUnread.FOLLOWED }

    /** The trackers that are only followed, where [kind] is not looked for: it asks something of those who work there (insights R15). */
    private fun leftOut(kind: InsightKind): List<Reached> =
        if (kind !in asksTheTeam) emptyList() else (if (kind == InsightKind.K4) insights.signs.trackers else insights.trackers).filter { it in insights.followed }

    val checked: List<InsightKind> = insights.kinds.filter { kind ->
        val not = unchecked(kind)
        (kind !in publicWorth || not.none { it.first == null }) && not.count { it.first != null } < (if (kind == InsightKind.K4) insights.signs.trackers else insights.trackers).size
    }

    /** What [kind] was worth here where it did not pass its gate (R9), in a tracker, or `null` for the whole product, or for its releases. */
    fun hidden(kind: InsightKind): List<Pair<Reached?, Reliability>> =
        if (kind in publicWorth) listOfNotNull(found.signed?.notRight?.get(kind)?.let { null to it }) else if (kind.predicts) found.signed?.hidden.orEmpty().toList() else emptyList()

    /** The day that those [trackers] were read on, the oldest of theirs, and the names of those that never were (R1, § Errors). */
    fun readOn(trackers: Collection<Reached> = insights.trackers): String {
        val day = trackers.mapNotNull { readAt[it.name] }.minOrNull()?.let { localTime(it).substringBefore(' ') } ?: NO_VALUE
        val never = insights.trackers.filter { it.name !in readAt }.mapNotNull { it.name }
        return if (never.isEmpty()) day else message("insights.without", day, never.joinToString(", "))
    }

    fun refreshedAt(one: Reached): String? = readAt[one.name]?.let(::localTime)

    /** What the page says of a tracker read long before the others (product R10). */
    val old: List<String> get() = oldReadings(insights.trackers) { readAt[it.name] }

    /** Since when HERMES has seen [one], in days, then in whole weeks (R6); nothing on the first day. */
    fun age(one: Pointed): String? {
        val days = ChronoUnit.DAYS.between(one.since, day).toInt()
        return if (days < 1) null else if (days < DAYS_IN_WEEK) message("insights.seen.days", days) else message("insights.seen.weeks", days / DAYS_IN_WEEK)
    }

    /** The buttons of [one] beside "Put aside" (§ What each button opens); those of a link to remove stand beside it, in the panel. */
    fun acts(one: Insight): List<Act> {
        one.release?.let { return acts(it, one.others) }
        one.trend?.let { return acts(it, one) }
        val about = one.about.first()
        val alone = one.others.singleOrNull()
        return when (one.fact) {
            Fact.HOLDS -> listOf(
                if (about.followed) read(about) else startState(about)?.let { state -> Act(message("insight.do.start", "${about.ref}"), about, listOf("state" to state) + listOfNotNull(about.postponed?.let { "removeLabels" to it })) }
                    ?: Act(message("backlog.edit", "${about.ref}"), about, emptyList()),
            )
            Fact.RELEASE_ENDS_BEFORE -> listOf(if (alone != null) move(alone, about) else if (about.followed) read(about) else move(about, one.others.minBy { it.item.milestoneDueDate.orEmpty() }))
            Fact.BLOCKER_POSTPONED -> about.postponed.orEmpty().let { label ->
                listOf(if (alone != null) Act(message("insight.do.putOff", "${alone.ref}", label), alone, listOf("addLabels" to label)) else if (about.followed) read(about) else Act(message("insight.do.takeUp", "${about.ref}"), about, listOf("removeLabels" to label)))
            }
            Fact.DONE_ELSEWHERE -> one.about.map { Act(message("insight.do.close", "${it.ref}"), it, listOf("closing" to "close")) }
            Fact.TOO_MUCH, Fact.GROWS, Fact.NEVER_DONE, Fact.RISES, Fact.SLOW, Fact.DROPS -> emptyList()
            // Without a link that can be removed here, the way is the tracker of the first one that waits.
            Fact.BLOCKER_NOT_DONE, Fact.CIRCLE -> if (links(one).any { address(it) != null }) emptyList() else listOf(read(one.others.firstOrNull() ?: about))
        }
    }

    /** Leads to [item] in its tracker, where nothing here changes it. */
    private fun read(item: InsightItem) = Act("", item, null)

    /**
     * The buttons of a [release] that holds too much (insights K4): the list of its work items, with those [moved] ticked and their next release chosen, one for each release of a tracker
     * that they leave, then the form that holds its due date, with its cautious date.
     */
    private fun acts(release: LateRelease, moved: List<InsightItem>): List<Act> {
        fun tracker(name: String?) = insights.trackers.first { it.name == name }
        val moves = moved.groupBy { it.ref.tracker to it.item.milestone.orEmpty() }.map { (from, items) ->
            val of = tracker(from.first)
            val names = items.size.let { if (it == 1) "${items.single().ref}" else message("insight.items", it) }
            val label = if (from.first in release.next) message("insight.do.move", names, release.nextNamed(from.first)) else message("insight.do.takeOut", names, of.named(from.second))
            Act(label, null, items.map { "select" to of.value(it.ref.number) } + listOf("fill-milestone" to (release.next[from.first] ?: REMOVE_MILESTONE)), FormPage(of, address(BacklogFilter(WorkItemState.OPEN, from.second, trackers = listOfNotNull(of.name))), "bulk-edit", Permission.WORK_ITEMS_WRITE))
        }
        val dates = release.product?.moves.orEmpty()
        val manages = viewer == null || Permission.PROJECT_MANAGE in viewer.permissions
        val date = release.date?.let { day ->
            // One date left behind in another tracker would be the next insight (§ The kinds).
            if (dates.any { (it.tracker to it.title) != release.dated } && (release.dated != null || manages)) {
                val filled = listOf("fill-dueDate" to "$day").takeIf { release.dated == null || dates.size > release.asked(insights.trackers).size }
                return@let Act(message("insight.do.dates", release.named, "$day"), null, filled, FormPage(null, release.link.address, "dates", Permission.PROJECT_MANAGE))
            }
            val (name, title) = release.dated ?: return@let Act(message("insight.do.date", release.named, "$day"), null, listOf("fill-dueDate" to "$day"), FormPage(null, release.link.address, "change", Permission.WORK_ITEMS_WRITE))
            val of = tracker(name)
            val milestone = releases[name].orEmpty().firstOrNull { it.title == title }
            Act(message("insight.do.date", of.named(title), "$day"), null, milestone?.let { listOf("edit" to "${it.id}", "fill-dueDate" to "$day") }, FormPage(of, keeping(listOfNotNull(of.name)), "filled", Permission.PROJECT_MANAGE))
        }
        return moves + listOfNotNull(date)
    }

    /** The buttons of what is counted: the list of the work items to look at, with the oldest of a K6 ticked where HERMES may write; for a K10, "To do", which starts with those in progress. */
    private fun acts(trend: Trend, one: Insight): List<Act> {
        fun open(names: Collection<String?>, label: String? = null) = address(BacklogFilter(WorkItemState.OPEN, label = label, trackers = if (names.size == insights.trackers.size && label == null) emptyList() else names.filterNotNull()))
        if (trend is Drop && trend.inProgress > 0 && Part.QUEUES in insights.trackers.first { it.name == trend.tracker }.profile.deliveryTracker.parts) {
            return listOf(Act(message("insight.do.openInProgress"), null, null, list = keeping(listOfNotNull(trend.tracker), "/to-do")))
        }
        trend.subject?.let { subject ->
            return one.others.filter { it.item.state == WorkItemState.OPEN }.flatMap { item -> item.subjects.filter { it.key == subject.key }.map { insights.of(item) to it.label } }.distinct()
                .map { (of, label) -> Act(message("insight.do.openSubject", of.named(subject.name)), null, null, list = open(listOf(of.name), label)) }
        }
        val list = open(one.trackers)
        val writable = one.others.filter { insights.of(it).tracker.writes }
        if (writable.isEmpty()) return listOf(Act(message("insight.do.openWork"), null, null, list = list))
        val ticked = writable.take(TICKED)
        return listOf(
            Act(
                message(if (ticked.size < writable.size) "insight.do.tickOldest" else "insight.do.tick", ticked.size), null, ticked.map { "select" to insights.of(it).value(it.ref.number) },
                FormPage(insights.of(ticked.first()), open(ticked.map { it.ref.tracker }.distinct()), "bulk-edit", Permission.WORK_ITEMS_WRITE), list,
            ),
        )
    }

    /** The state that starts [item]: the first one that feeds the queue "Development" among those that its form offers. */
    private fun startState(item: InsightItem): String? = insights.of(item).profile.let { profile ->
        profile.workQueues?.stateQueues?.development.orEmpty().firstNotNullOfOrNull { wanted -> profile.dependencies?.workflowStates?.firstOrNull { it.equals(wanted, ignoreCase = true) } }
    }

    /** Moves [item] to the release of [to], when its tracker has an open one of that name. */
    private fun move(item: InsightItem, to: InsightItem): Act = to.item.milestone.orEmpty().let { release ->
        Act(message("insight.do.move", "${item.ref}", release), item, listOf("milestone" to release).takeIf { releases[item.ref.tracker].orEmpty().any { it.title == release } })
    }

    /** Removes the link by which [item] waits for [blocker], where its form does: HERMES may write the descriptions, and that of [item] names it (backlog R13). */
    fun unlink(item: InsightItem, blocker: InsightItem): Act {
        val of = insights.of(item)
        fun declared() = of.profile.dependencies?.let { declaredBlockers(item.item.description, it.sectionFormat(of.profile.deliveryTracker.workItemLink, of.profile.requestLink, found.links[of]?.reader)).workItems }.orEmpty()
        val offered = item.ref.tracker == blocker.ref.tracker && of.tracker.writes && Capability.DESCRIPTION_WRITES in of.tracker.capabilities && blocker.ref.number in declared()
        return Act(message("insight.do.unlink"), item, listOf("unblock" to "${blocker.ref.number}").takeIf { offered })
    }

    private fun links(one: Insight): List<Act> = one.items.take(LISTED).flatMap { item -> one.blockersOf(item).map { unlink(item, it) } }

    /** The button that the block of another page shows (R3): the first one; among those that remove a link, its label says which. */
    fun first(one: Insight): Act? = acts(one).firstOrNull() ?: one.items.take(LISTED).firstNotNullOfOrNull { item ->
        one.blockersOf(item).firstNotNullOfOrNull { blocker ->
            unlink(item, blocker).takeIf { address(it) != null }?.let { Act(message("insight.do.unlink.label", "${item.ref}", "${blocker.ref}"), item, it.fill) }
        }
    }

    /** The form that [act] opens (R10); `null` when nobody may send it: the link to the work item in its tracker then takes its place. */
    fun address(act: Act): String? {
        val page = act.at
        if (page == null && act.list != null) return act.list.takeIf { mayAnswer }
        val of = if (page != null) page.of else insights.of(act.item!!)
        if (act.fill == null || !mayAnswer || of?.tracker?.writes == false || page != null && viewer != null && page.needs !in viewer.permissions) return null
        if (page != null) return "${page.address.fromInsights()}&${act.fill.formUrlEncode()}#${page.id}"
        return "${of!!.workItems}/${act.item!!.ref.number}/edit?" + (listOf("from" to FROM_INSIGHTS) + act.fill.map { (field, value) -> "fill-$field" to value }).formUrlEncode()
    }

    /** Every form that the buttons of [one] open: an answer leads to no other address. */
    fun forms(one: Insight): List<String> = (acts(one) + links(one)).mapNotNull(::address)
}

/**
 * The block of the insights above the list of another page (insights R3): those that this page [holds], the heaviest first, as many as
 * the profile says, then the number of the others; `null` when there is none, and for a view opened by a share link (R14).
 */
internal suspend fun Insights?.block(call: ApplicationCall, store: LocalStore, holds: (Insight) -> Boolean): (FlowContent.() -> Unit)? {
    if (this == null || settings.perPage == 0) return null
    val (sight, held) = held(call, store, holds) ?: return null
    if (held.isEmpty()) return null
    return {
        section("card seen") {
            id = "insights-block"
            h2 { +message("insights.heading") }
            div {
                for (one in held.take(settings.perPage)) {
                    val (fact, _, suggests) = one.insight.sentences()
                    div("actions") {
                        p {
                            strong { sentence(fact) }
                            +" "
                            sentence(suggests)
                        }
                        sight.first(one.insight)?.let { act(one, it, sight, orElse = true) }
                    }
                }
                val more = held.size - settings.perPage
                if (more > 0) p { a(href = INSIGHTS_PAGE) { +message("insights.more", more) } }
            }
        }
    }
}

/**
 * What the go/no-go of a release says beside its checks (forecast R20): the fact of the insight that this release holds too much, or else the one of a release of the product
 * that it is a part of, among those that it [holds], with the link to the insights; `null` without one, and as for a [block].
 */
internal suspend fun Insights?.tooMuch(call: ApplicationCall, store: LocalStore, holds: (LateRelease) -> Boolean): (FlowContent.() -> Unit)? {
    if (this == null || settings.perPage == 0) return null
    val (_, held) = held(call, store) { insight -> insight.release?.let(holds) == true } ?: return null
    val late = held.minByOrNull { it.insight.ofSeveralTrackers } ?: return null
    return {
        p {
            +message("gate.insight")
            +" "
            sentence(late.insight.sentences().first())
            +" "
            a(href = INSIGHTS_PAGE) { +message("insights.heading") }
        }
    }
}

/**
 * The insights that the weekly report proposes (insights R3): the first [PROPOSED] of those that it [holds], less those that its
 * address [removed], each with the link that removes it, at the address that [without] gives for its name; `null` as for a [block].
 */
internal suspend fun Insights?.proposals(
    call: ApplicationCall, store: LocalStore, removed: List<String>, holds: (Insight) -> Boolean, without: (String) -> String,
): (FlowContent.() -> Unit)? {
    val (_, held) = this?.held(call, store, holds) ?: return null
    // The name is short, and says nothing of the tracker in the address.
    val kept = held.factsFirst().take(PROPOSED).map { it to "${it.kind} ${it.subject}".hashCode().toUInt().toString(16) }.filter { it.second !in removed }
    if (kept.isEmpty()) return null
    return {
        section("card seen") {
            id = "insights-block"
            h2 { +message("insights.heading") }
            div {
                for ((one, name) in kept) {
                    val (fact, _, suggests) = one.insight.sentences()
                    div("actions") {
                        p {
                            strong { sentence(fact) }
                            +" "
                            sentence(suggests)
                        }
                        a(href = without(name)) {
                            attributes["aria-label"] = message("insights.remove") + colon() + fact.joinToString("", transform = ::text)
                            +message("insights.remove")
                        }
                    }
                }
            }
        }
    }
}

/**
 * What the home page says of the insights (skeleton R36): how many the page "What HERMES sees" shows, and the first fact to say in one line;
 * `null` when nothing could be checked, in a shared view (insights R3) and for who may not read the work items (insights R14).
 */
internal suspend fun Insights.seen(call: ApplicationCall, store: LocalStore): Pair<Int, (FlowOrPhrasingContent.() -> Unit)?>? {
    if (call.viewer?.shared == true) return null
    val sight = sight(call, store)
    if (!sight.mayRead || sight.found.read.values.sum() == 0 || sight.checked.isEmpty()) return null
    return sight.shown.size to sight.shown.factsFirst().firstOrNull()?.let { one -> { sentence(one.insight.sentences().first()) } }
}

/** These insights where the place is short (insights R3): what K5 to K8 and K10 count comes after what asks for a decision today, each in its order. */
private fun List<Pointed>.factsFirst(): List<Pointed> = sortedBy { it.insight.trend != null }

/** What another page may show of the insights that it [holds] (insights R3, R14). */
private suspend fun Insights.held(call: ApplicationCall, store: LocalStore, holds: (Insight) -> Boolean): Pair<Sight, List<Pointed>>? {
    val viewer = call.viewer
    if (viewer?.shared == true || !viewer.mayRead("/work-items")) return null
    // A page stays without them when they cannot be computed: HERMES says why in the background (R6).
    val sight = runCatching { sight(call, store) }.getOrElse { if (it is CancellationException) throw it else return null }
    return sight to sight.shown.filter { holds(it.insight) }
}

private suspend fun Insights.sight(call: ApplicationCall, store: LocalStore): Sight {
    val found = current()
    fun <T : Any> each(of: (DeliveryTrackerSettings) -> T?): Map<String?, T> = trackers.mapNotNull { one -> of(one.profile.deliveryTracker)?.let { one.name to it } }.toMap()
    return withContext(Dispatchers.IO) {
        Sight(
            this@sight, found, call.viewer, today(), store.insightAnswers(),
            readAt = each { store.refreshedAt(it.apiUrl, it.project) },
            releases = each { of -> store.milestones(of.apiUrl, of.project).filter { it.open } },
        )
    }
}

/** The page of the [insights] and their answers (insights R1, R10 to R12); [notHere] names the trackers that the profile leaves out of the page (product R48). */
internal fun Application.insightsPage(insights: Insights, store: LocalStore, notice: Notice, notHere: List<String> = emptyList()) {
    routing {
        get(INSIGHTS_PAGE) {
            val sight = insights.sight(call, store)
            val outcomes = if (sight.mayRead) withContext(Dispatchers.IO) { store.outcomes() } else emptyList()
            call.respondHtml {
                pageHead(message("insights.title"))
                page(INSIGHTS_PAGE, call.viewer) { insights(sight, outcomes, notice.take(), notHere) }
            }
        }
        post("$INSIGHTS_PAGE/answer") {
            if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
            val form = call.receiveParameters()
            val name = form["insight"].orEmpty()
            val kind = InsightKind.entries.firstOrNull { it.name == name.substringBefore(' ') }
            val answer = InsightAnswer.entries.firstOrNull { it.name.lowercase() == form["answer"] }
            if (kind == null || answer == null) return@post call.seeOther(INSIGHTS_PAGE)
            val subject = name.substringAfter(' ', "")
            if (answer == InsightAnswer.AGAIN) {
                // Of an insight, its answer goes; of a kind, the count of its answers starts again (R11, R12).
                withContext(Dispatchers.IO) { if (subject.isEmpty()) store.answerInsight(Answered(kind, subject, answer, "${insights.today()}")) else {
                    store.forgetAnswer(kind, subject)
                    store.forgetOutcome(kind, subject)
                } }
                notice.set(message("insights.said.$answer"))
                return@post call.seeOther(INSIGHTS_PAGE)
            }
            val sight = insights.sight(call, store)
            val one = sight.found.insights.firstOrNull { it.kind == kind && it.subject == subject }?.takeIf { sight.mayRead }
            val leadsTo = one?.let { if (answer == InsightAnswer.APPLIED) form["open"].takeIf { asked -> asked in sight.forms(it.insight) } else INSIGHTS_PAGE }
            if (one == null || leadsTo == null) {
                notice.set(message("insights.gone"), failed = true)
                return@post call.seeOther(INSIGHTS_PAGE)
            }
            withContext(Dispatchers.IO) {
                store.answerInsight(Answered(kind, subject, answer, "${sight.day}", one.insight.figure, form["reason"].orEmpty().trim().take(REASON_LENGTH)))
                // The fact and what it changes, with the chance and the cautious date of that day.
                insights.outcomes.keep(one, answer, one.insight.sentences().take(2).joinToString(" ") { it.joinToString("", transform = ::text) })
            }
            if (answer != InsightAnswer.APPLIED) notice.set(message("insights.said.$answer", "${sight.day.plusDays(LATER_DAYS.toLong())}"))
            call.seeOther(leadsTo)
        }
    }
}

private fun MAIN.insights(sight: Sight, outcomes: List<InsightOutcome>, said: Said?, notHere: List<String>) {
    val insights = sight.insights
    val settings = insights.settings
    pageTitle(
        message("insights.heading"),
        line = if (sight.mayRead) ({ projectLines(insights.trackers, { it }) { refreshed(sight.refreshedAt(it)) } }) else null,
    ) { if (sight.mayRead) refreshButton(INSIGHTS_PAGE, emptyList()) }
    if (sight.mayRead) {
        oldReadingsLine(sight.old)
        notInThisPage(notHere)
    }
    lastNotice(said, sight.viewer)
    if (insights.trackers.isEmpty()) return
    if (sight.found.read.values.sum() == 0) {
        p { +message("backlog.empty") }
        return
    }
    if (sight.shown.isEmpty()) {
        p {
            +(if (sight.checked.isEmpty()) message("insights.unchecked") else message(if (sight.found.insights.isEmpty()) "insights.nothing" else "insights.nothingElse", sight.checked.size, sight.readOn()))
        }
    } else if (!sight.mayRead) {
        p { +message("insights.notYourRole", sight.shown.size) }
        return
    }
    sight.shown.take(settings.shown).forEach { insight(it, sight) }
    val more = sight.shown.drop(settings.shown)
    if (more.isNotEmpty()) fold("insights-more", message("insights.more", more.size), message("insights.more.holds")) { more.forEach { insight(it, sight) } }
    if (sight.mayRead) {
        putAside(sight)
        rarelyFollowed(sight)
        cameOfIt(outcomes)
    }
    checks(sight)
}

/** The insights put aside (insights R11): the fact, the answer, its day and its reason, and how to have it back. */
private fun FlowContent.putAside(sight: Sight) {
    if (sight.aside.isEmpty()) return
    fold("insights-aside", message("insights.aside"), message("insights.aside.holds", sight.aside.size)) {
        ul {
            for ((one, answer) in sight.aside) li {
                sentence(one.insight.sentences().first())
                under { +listOf(message("insights.${answer.answer}"), answer.day, answer.reason).filter { it.isNotEmpty() }.joinToString(" · ") }
                showAgain(one.kind, one.subject, sight)
            }
        }
    }
}

/** The kinds rarely followed here (insights R12): how often, what they point out now, and how to have them back. */
private fun FlowContent.rarelyFollowed(sight: Sight) {
    if (sight.rare.isEmpty()) return
    fold("insights-rarely", message("insights.rarely"), message("insights.rarely.holds")) {
        for ((kind, applied) in sight.rare) {
            h2 { +message("insight.$kind") }
            p { +message("insights.rarely.count", applied, ANSWERS_READ) }
            showAgain(kind, "", sight)
            sight.ofRare(kind).forEach { insight(it, sight) }
        }
    }
}

/** What HERMES checks (insights R1): each kind with what it looks for, how reliable it is and how many it gives, or why it was not checked (R17). */
private fun FlowContent.checks(sight: Sight) {
    val insights = sight.insights
    h2 { +message("insights.checks") }
    dl("card features") {
        val list = this
        for (kind in insights.kinds) div {
            list.dt { +message("insight.$kind") }
            list.dd {
                +message("insight.$kind.what", insights.settings.holdsAtLeast)
                if (kind in sight.checked) {
                    val hidden = sight.hidden(kind)
                    val public = publicWorth[kind]
                    val shown = sight.found.insights.count { it.kind == kind }
                    under { +listOfNotNull(if (public != null) message("insight.predicted", public.sign.of100.right, public.control.of100.right) else if (kind.predicts) message("insight.$kind.public") else message("insight.isFact", sight.readOn()), message("insight.count", shown).takeIf { shown > 0 || hidden.isEmpty() }).joinToString(" ") }
                    for ((one, worth) in hidden) under {
                        if (one == null && public == null) +(message("insight.productReleases") + colon())
                        +of(one, message(if (worth.oftenRight) "insight.hidden" else "insight.hidden.wrong", *worth.said()))
                    }
                }
                if (kind == InsightKind.K2 && kind in sight.checked && insights.settings.postponed.isEmpty()) under {
                    +message("insight.K2.noLabel")
                    settingLink(insights.trackers.first().profile, "insights.postponed", sight.viewer)
                }
                for ((one, why) in sight.unchecked(kind)) under {
                    if (why == SignUnread.TOO_SHORT) {
                        +listOfNotNull(message("insight.unchecked.$why.$kind"), sight.found.signed!!.tooShort[kind]?.let { message("insight.unchecked.$why.from", "$it") }).joinToString(" ")
                    } else {
                        +of(one, message("insight.unchecked.$why", "$SIGN_ITEMS"))
                    }
                    val key = when (why) {
                        LinksUnread.NOT_DESCRIBED -> "dependencies.headings"
                        SignUnread.NOT_RECORDED -> "learning.record"
                        SignUnread.NO_SUBJECT -> "dependencies.themes"
                        else -> null
                    }
                    if (key != null) settingLink((one ?: insights.trackers.first()).profile, key, sight.viewer)
                }
                val uncounted = if (kind == InsightKind.K4) sight.found.signed?.uncounted.orEmpty() else emptyList()
                if (uncounted.isNotEmpty()) under { +message("insight.uncounted", uncounted.joinToString(", ") { it.release.name }, uncounted.flatMap { it.lacksText() }.distinct().joinToString(" ")) }
            }
        }
    }
}

/** [text] as a page says it of the tracker [one], or of the whole product. */
private fun of(one: Reached?, text: String): String = one?.said(text) ?: text

/** An insight in its five parts, and its buttons (insights R2, R10, R11). */
private fun FlowContent.insight(one: Pointed, sight: Sight) = section("card") {
    val insight = one.insight
    val (fact, changes, suggests) = insight.sentences()
    h2 { sentence(fact) }
    insight.about.singleOrNull()?.let { p(SECONDARY) { sentence(listOf(it, " ${it.item.title}")) } }
    p { sentence(changes) }
    p { sentence(suggests) }
    insight.release?.asked(sight.insights.trackers).orEmpty().forEach { p { +it.askText() } }
    val measured = insight.reliability?.let { worth -> worthText(worth) + if (insight.release?.product == null || worth.signHere) "" else ", " + message("insight.worth.ofTracker") }
    p(SECONDARY) { +listOfNotNull(measured ?: message("insights.read", sight.readOn(insight.items.map(sight.insights::of).toSet())), sight.age(one)).joinToString(" · ") }
    val acts = sight.acts(insight)
    if (acts.isNotEmpty()) div("actions") { for (act in acts) act(one, act, sight, orElse = true) }
    if (sight.mayAnswer) details {
        summary {
            attributes["aria-label"] = message("insights.putAside") + colon() + fact.joinToString("", transform = ::text)
            +message("insights.putAside")
        }
        answer(one.kind, one.subject) {
            label {
                +message("insights.reason")
                +" "
                input(type = InputType.text, name = "reason") { maxLength = "$REASON_LENGTH" }
            }
            div("actions") { for (answer in listOf(InsightAnswer.LATER, InsightAnswer.USELESS)) answers(message("insights.$answer"), answer) }
        }
        note { +message("insights.putAside.how") }
    }
    details {
        // The only buttons of this insight are in it.
        open = acts.isEmpty()
        summary { +message("insights.origin") }
        insight.release?.let { chanceOrigin(it, insight.others, sight) }
        insight.trend?.let { trend ->
            for (line in trend.origin()) p { +line }
            if (trend is Drop && trend.daysOff > 0) exampleDaysOff(sight.insights.trackers.first { it.name == trend.tracker }.profile.exampleDays(), "insight.DROPS.exampleDays")
        }
        insight.effect?.takeIf { it.counts }?.let { effect ->
            p {
                +message("insight.effect.origin")
                if (insight.fact == Fact.RELEASE_ENDS_BEFORE) +" ${message("insight.effect.moved")}"
                +" "
                whatIf(effect.link, effect.out)
            }
        }
        if (insight.items.isNotEmpty()) ul {
            for (item in insight.items.take(LISTED)) li {
                div("actions") {
                    span {
                        sentence(listOf(item, listOfNotNull(" ${item.item.title}", item.item.milestone).joinToString(" · ")))
                        if (insight.fact == Fact.DONE_ELSEWHERE && item.item.state == WorkItemState.CLOSED) {
                            +" "
                            stateChip(open = false)
                        }
                    }
                    for (blocker in insight.blockersOf(item)) div("actions") {
                        span { sentence(listOf("${message("waiting.waitsFor")} ", blocker)) }
                        act(one, sight.unlink(item, blocker), sight, spoken = message("insight.do.unlink.label", "${item.ref}", "${blocker.ref}"))
                    }
                }
            }
        }
        if (insight.items.size > LISTED) p { +message("insights.andMore", insight.items.size - LISTED) }
    }
}

/** How often a kind that predicts was right with its sign and without it, here or on public projects (insights R8). */
private fun worthText(worth: Reliability): String {
    val place = if (!worth.signHere) "public" else if (worth.controlHere) "here" else "control"
    return message("insight.worth.$place", *worth.said())
}

/** The numbers of a sentence that says what a kind was worth: those of the project as they are, those of the public projects for 100 cases (insights R8). */
private fun Reliability.said(): Array<Any> = listOf(if (signHere) sign else sign.of100, if (controlHere) control else control.of100).flatMap { listOf(it.right, it.cases) }.toTypedArray()

/** What K5 to K8 and K10 counted, at the start of "Where this comes from" (insights § The sentences of the signs). */
private fun Trend.origin(): List<String> {
    val counted = when (this) {
        is Growth -> message("insight.GROWS.origin")
        is NeverDone -> message("insight.NEVER_DONE.origin", reached, months, done)
        is Rise -> message("insight.RISES.origin")
        is Slow -> message("insight.SLOW.origin", done, read, othersDone, othersRead)
        is Drop -> message("insight.DROPS.origin", "$day")
    }
    return listOf(counted) + listOfNotNull(bursts.joinToString(", ").ifEmpty { null }?.let { message("insight.bursts", it) })
}

/** What the chance of a [release] that holds too much rests on (insights K4): its page explains it, and shows there what it becomes without the work items [moved]. */
private fun FlowContent.chanceOrigin(release: LateRelease, moved: List<InsightItem>, sight: Sight) {
    p {
        +message("insight.TOO_MUCH.origin")
        +" "
        whatIf(release.link, moved)
    }
    if (moved.isNotEmpty() && sight.found.unread.keys.any { it.name in release.trackers }) p { +message("insight.TOO_MUCH.unlinked") }
}

/** The link to the page of a [release], which compares it there with what it becomes without the work items [out], if any (machine-learning R49). */
private fun FlowContent.whatIf(release: PageLink, out: List<InsightItem>) =
    a(href = release.address + if (out.isEmpty()) "" else "?${out.map { "without" to if (release.ofProduct) "${it.ref}" else "${it.ref.number}" }.formUrlEncode()}#what-if") { +message(if (out.isEmpty()) "insight.openRelease" else "insight.TOO_MUCH.whatIf", release.name) }

/** The button of [act], which a screen reader names [spoken] where several say the same; [orElse], the link to its work item in its tracker when nobody may send its form (insights R10). */
private fun FlowContent.act(one: Pointed, act: Act, sight: Sight, spoken: String? = null, orElse: Boolean = false) {
    val opens = sight.address(act)
    if (opens == null) {
        if (orElse) act.list?.let { a(href = it) { +if (act.fill == null) act.label else message("insight.do.openWork") } } ?: act.item?.let { linked(message("insight.open", "${it.ref}"), it.item.webUrl) } ?: one.insight.release?.link?.let { a(href = it.address) { +message("insight.openRelease", it.name) } }
        return
    }
    answer(one.kind, one.subject) {
        input(type = InputType.hidden, name = "open") { value = opens }
        // In the list of the work items the buttons are many: each is a word of its line.
        answers(act.label, InsightAnswer.APPLIED, spoken, TEXT_BUTTON.takeIf { spoken != null })
    }
}

/** "Show again" of an insight put aside, or of a kind when [subject] is empty (insights R11, R12). */
private fun FlowContent.showAgain(kind: InsightKind, subject: String, sight: Sight) {
    if (sight.mayAnswer) answer(kind, subject) { answers(message("insights.again"), InsightAnswer.AGAIN) }
}

/** The form that answers the insight of that [kind] and [subject] (insights § Interfaces). */
private fun FlowContent.answer(kind: InsightKind, subject: String, content: FORM.() -> Unit) = form(action = "$INSIGHTS_PAGE/answer", method = FormMethod.post) {
    input(type = InputType.hidden, name = "insight") { value = "$kind $subject" }
    content()
}

/** A button of such a form: what it says, and the [answer] that it sends. */
private fun FlowContent.answers(label: String, answer: InsightAnswer, spoken: String? = null, look: String? = null) = button(type = ButtonType.submit, name = "answer", classes = look) {
    value = answer.name.lowercase()
    if (spoken != null) attributes["aria-label"] = spoken
    +label
}

/** The milestones that move with this release and whose date HERMES cannot change in one of the [trackers] (insights R10). */
internal fun LateRelease.asked(trackers: List<Reached>): List<DateMove> = product?.moves.orEmpty().filter { move -> move.number == 0L || !trackers.first { it.name == move.tracker }.tracker.writes }

/** What to ask for a due date that HERMES cannot change (insights R10). */
internal fun DateMove.askText(): String = message("productRelease.dates.ask", "$title · $tracker", "$to")

/** What this insight says, what it changes, and what HERMES suggests (insights § The sentences of the facts), each in pieces: texts, and work items to link. */
private fun Insight.sentences(): List<List<Any>> {
    release?.let { return it.sentences(others) }
    trend?.let { return it.sentences(fact, byTracker) }
    val subject = about.first()
    val concerned = if (fact == Fact.CIRCLE || fact == Fact.DONE_ELSEWHERE) about else others
    val who = concerned.singleOrNull() ?: concerned.size
    val label = subject.postponed.orEmpty()
    val arguments: List<Any> = when (fact) {
        Fact.HOLDS -> listOf(subject, figure, label, byTracker.entries.joinToString(", ") { (tracker, count) -> message("insight.HOLDS.tracker", count, tracker.orEmpty()) }, freed)
        Fact.RELEASE_ENDS_BEFORE -> listOf(who, subject) + listOf(subject, concerned.first()).flatMap { listOf(it.item.milestone.orEmpty(), it.item.milestoneDueDate.orEmpty()) }
        Fact.BLOCKER_POSTPONED, Fact.BLOCKER_NOT_DONE -> listOf(who, subject, label)
        Fact.CIRCLE -> listOf(who, about)
        Fact.DONE_ELSEWHERE -> listOf(who, others)
        Fact.TOO_MUCH, Fact.GROWS, Fact.NEVER_DONE, Fact.RISES, Fact.SLOW, Fact.DROPS -> emptyList()
    }
    val several = if (fact != Fact.HOLDS && who is Int) ".several" else ""
    val holds = if (fact != Fact.HOLDS) "" else (if (label.isEmpty()) "" else ".postponed") + if (byTracker.keys == setOf(subject.ref.tracker)) "" else ".trackers"
    // What only those who work in the tracker of this one could do is not suggested (R15).
    val followed = if (!subject.followed || fact == Fact.BLOCKER_NOT_DONE || fact == Fact.CIRCLE || fact == Fact.RELEASE_ENDS_BEFORE && who !is Int) "" else ".followed"
    val (said, changes, suggests) = listOf("insight.$fact$holds$several", "insight.$fact.changes$several", "insight.$fact.suggests$several$followed").map { pieces(it, arguments) }
    return listOf(said, changes + effectSentence(), suggests)
}

/** What the suggestion changes to its release, at the end of what the insight changes; nothing when it is too little (insights R5). */
private fun Insight.effectSentence(): List<Any> {
    if (unweighed) return listOf(" " + message("insight.effect.unknown"))
    val effect = effect?.takeIf { it.counts } ?: return emptyList()
    val key = if (effect.after == null) "nothing" else if (effect.days <= 0) "chance" else if (effect.points > 0) "both" else "date"
    return listOf(" ") + pieces("insight.effect.$key", listOf(effect.out, effect.link, effect.days, "${effect.date}", "${effect.before.chance}", "${effect.chance}"))
}

/** The sentences of what K5 to K8 counted, with the figure of each tracker of a product of several (insights § The sentences of the signs). */
private fun Trend.sentences(fact: Fact, byTracker: Map<String?, Int>): List<List<Any>> {
    val arguments: List<Any> = when (this) {
        is Growth -> listOf(opened, closed, then, open)
        is NeverDone -> listOf(count, months, rate, share)
        is Rise -> listOf(subject.name, count, decimal(usual), expected)
        is Slow -> listOf(subject.name, share, othersShare, lost, read)
        is Drop -> return sentences()
    }
    fun figure(of: Int) = when (this) {
        is Growth -> if (of > 0) "+$of" else "$of"
        is Slow -> "$of %"
        else -> "$of"
    }
    val trackers = byTracker.entries.mapNotNull { (tracker, of) -> tracker?.let { message("insight.HOLDS.tracker", figure(of), it) } }
    val (said, changes, suggests) = listOf("", ".changes", ".suggests").map { pieces("insight.$fact$it", arguments) }
    return listOf(if (trackers.isEmpty()) said else said + " " + message("insight.byTracker", trackers.joinToString(", ")), changes, suggests)
}

/** The sentences of a pace that drops, which name its tracker, and lead to the panel "Team flow" of its work items where its profile names the workflow states that this panel reads (insights § The sentences of the signs). */
private fun Drop.sentences(): List<List<Any>> = listOf(
    pieces("insight.DROPS", listOf(done, usual, tracker?.let { " " + message("insight.DROPS.in", it) }.orEmpty() + if (lastYear) message("insight.DROPS.lastYear") else "")),
    listOf(message("insight.DROPS.changes") + if (daysOff > 0) " " + message("insight.DROPS.daysOff", daysOff) else ""),
    if (waiting != null) listOf(message("insight.DROPS.suggests.followed", waiting!!))
    else if (!namesStates) listOf(message("insight.DROPS.suggests.none"))
    else pieces("insight.DROPS.suggests", listOf(PageLink(message("insight.DROPS.flow"), address(BacklogFilter(WorkItemState.OPEN, trackers = listOfNotNull(tracker))) + "#$TEAM_FLOW"))),
)

/** The sentences of a release that holds too much, out of which HERMES suggests to move the work items [moved], when they are enough (insights § The sentences of the signs). */
private fun LateRelease.sentences(moved: List<InsightItem>): List<List<Any>> {
    // Those of a same tracker go to a same release.
    val moves = moved.groupBy { it.ref.tracker }
    val arguments: List<Any> = listOf(link, "$chance", "$due", spare, "$then", "${date ?: ""}", late, moved, moves.keys.singleOrNull().let { if (it in next) nextNamed(it) else "" }, waiting, waiting.size)
    fun said(vararg keys: String?) = keys.filterNotNull().flatMapIndexed { index, key -> (if (index > 0) listOf(" ") else emptyList()) + pieces("insight.TOO_MUCH$key", arguments) }
    val byTracker = moves.takeIf { it.size > 1 }.orEmpty().flatMap { (tracker, items) ->
        (if (tracker in next) pieces("insight.TOO_MUCH.suggests.move", listOf(items, nextNamed(tracker))) else pieces("insight.TOO_MUCH.suggests.takeOut", listOf(items, title))) + " "
    }
    val enough = if (moves.size > 1) ".suggests.becomes" else if (moves.keys.singleOrNull() in next) ".suggests" else ".suggests.out"
    return listOf(
        said(if (product == null) "" else ".product"),
        said(if (date == null) ".changes.far" else ".changes", if (moved.isEmpty() && spare > 0) ".changes.notEnough" else null),
        byTracker + said(enough.takeIf { moved.isNotEmpty() }, if (date == null) ".suggests.cut".takeIf { moved.isEmpty() } else if (moved.isEmpty()) ".suggests.date" else ".suggests.orDate", ".suggests.waits".takeIf { waiting.isNotEmpty() }),
    )
}

/** The sentence [key] of the catalogue in pieces (insights R2). A number goes in at once, as it may choose the words; the rest afterwards, and is never read as a pattern. */
private fun pieces(key: String, arguments: List<Any>): List<Any> {
    val text = message(key, *arguments.mapIndexed { index, argument -> argument as? Int ?: "{$index}" }.toTypedArray<Any>())
    var from = 0
    return PLACE.findAll(text).toList().flatMap { place ->
        val before = text.substring(from, place.range.first)
        from = place.range.last + 1
        val argument = arguments[place.groupValues[1].toInt()]
        listOf(before) + if (argument is List<*>) namedOf(argument.filterIsInstance<InsightItem>()) else listOf(argument)
    } + text.substring(from)
}

/** The [items] as a sentence names them: the first ones, then the number of the others. */
private fun namedOf(items: List<InsightItem>): List<Any> =
    items.take(NAMED).flatMapIndexed { index, item -> if (index == 0) listOf(item) else listOf(", ", item) } + listOfNotNull((items.size - NAMED).takeIf { it > 0 }?.let { " " + message("insights.andMore", it) })

private fun text(piece: Any): String = when (piece) {
    is InsightItem -> "${piece.ref}"
    is PageLink -> piece.name
    else -> "$piece"
}

/** A page of HERMES in a sentence: its [name] and its [address]. That of a release has the name of its tracker when the product has several (product R12). */
private class PageLink(val name: String, val address: String, val ofProduct: Boolean = false)

private val LateRelease.link: PageLink
    get() = product?.let { PageLink(title, productReleaseAddress(it.id), ofProduct = true) } ?: PageLink(listOfNotNull(title, tracker).joinToString(" · "), releaseAddress(title, tracker))
private val LateRelease.named: String get() = link.name

/** The release that the work items of a [tracker] would go to, with the name of this one when the release is that of the product. */
private fun LateRelease.nextNamed(tracker: String?): String = listOfNotNull(next.getValue(tracker), tracker.takeIf { product != null }).joinToString(" · ")
private val Effect.link: PageLink get() = PageLink(listOfNotNull(title, tracker).joinToString(" · "), releaseAddress(title, tracker))

/** Writes the [pieces] of a sentence, each work item as a link to its tracker, and each page of HERMES as a link to it. */
private fun FlowOrPhrasingContent.sentence(pieces: List<Any>) = pieces.forEach {
    when (it) {
        is InsightItem -> linked(text(it), it.item.webUrl)
        is PageLink -> a(href = it.address) { +text(it) }
        else -> +text(it)
    }
}
