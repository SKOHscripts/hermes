package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.forecast.Bottleneck
import com.skohscripts.hermes.core.forecast.DeliveryTime
import com.skohscripts.hermes.core.forecast.StuckItems
import com.skohscripts.hermes.core.forecast.Throughput
import com.skohscripts.hermes.core.forecast.deliveryTime
import com.skohscripts.hermes.core.forecast.flowItems
import com.skohscripts.hermes.core.forecast.stateBottlenecks
import com.skohscripts.hermes.core.forecast.stuckItems
import com.skohscripts.hermes.core.forecast.teamThroughput
import com.skohscripts.hermes.core.learning.AHEAD
import com.skohscripts.hermes.core.product.ItemRef
import com.skohscripts.hermes.core.profile.Profile
import kotlinx.datetime.LocalDate
import kotlinx.html.FlowContent
import kotlinx.html.ThScope
import kotlinx.html.caption
import kotlinx.html.p
import kotlinx.html.strong
import kotlinx.html.table
import kotlinx.html.tbody
import kotlinx.html.td
import kotlinx.html.th
import kotlinx.html.thead
import kotlinx.html.tr
import java.util.Locale

/** The team flow on a day (forecast R24): [bottlenecks] and [stuck] are `null` when the profile names no workflow state. */
internal class TeamFlow(
    val throughput: Throughput,
    val delivery: DeliveryTime,
    val bottlenecks: List<Bottleneck>?,
    val stuck: StuckItems?,
    val items: Map<Long, WorkItem>,
    /** The name of its tracker, when the product has several (product R3). */
    val tracker: String? = null,
    /** What was learned of the time to leave a state, and that time for each of the stuck work items (machine-learning R20). */
    val learned: LearnedStays? = null,
    val remaining: Map<Long, ItemTime> = emptyMap(),
)

/** The team flow on [today]: the bottlenecks over the [listed] work items, the rest over the whole cache (forecast R24), with what was learned of their [times]. */
internal fun teamFlow(profile: Profile, cached: List<WorkItem>, listed: List<WorkItem>, today: LocalDate, tracker: String? = null, times: Times? = null): TeamFlow {
    val states = profile.dependencies?.workflowStates.orEmpty()
    val nearFinal = profile.dependencies?.nearFinalStates.orEmpty()
    val flow = flowItems(cached, states)
    val delivery = deliveryTime(flow)
    // The correction of the reference: the 85th percentile is the delivery time itself (forecast R23).
    val stuck = if (states.isEmpty()) null else stuckItems(flow, nearFinal, today, delivery.medianDays, delivery.days, profile.backlog.listLength)
    val learned = times?.leaving
    val rows = stuck?.rows.orEmpty().map { it.item }.toSet()
    return TeamFlow(
        teamThroughput(flow, nearFinal, today.toString(), profile.forecast.throughputWeeks), delivery,
        if (states.isEmpty()) null else stateBottlenecks(flowItems(listed, states), states, nearFinal, today),
        stuck,
        cached.associateBy { it.number },
        tracker,
        learned,
        if (learned?.refused != false) emptyMap() else flow.filter { it.id in rows }.mapNotNull(times::leaving).associateBy { it.item },
    )
}

private fun days(value: Number) = message("flow.days", if (value is Double) "%.1f".format(Locale.ROOT, value) else "$value")

/** The panel "Team flow" of the page of work items (forecast R24), with a block for each tracker (product R43). */
internal fun FlowContent.teamFlow(flows: List<TeamFlow>) = fold("team-flow", message("flow.heading"), message("flow.holds")) {
    for (flow in flows) {
        trackerHeading(flow.tracker)
        flowOf(flow)
    }
}

private fun FlowContent.flowOf(flow: TeamFlow) {
    throughputLine(flow.throughput)
    val delivery = flow.delivery
    if (delivery.sampleSize > 0) p { +message("flow.delivery", "${delivery.targetPercent}", "${delivery.days}", "${delivery.medianDays}", delivery.sampleSize) }
    fun FlowContent.item(number: Long) {
        linked("${ItemRef(flow.tracker, number)}", flow.items[number]?.webUrl?.ifEmpty { null })
        +" ${flow.items[number]?.title.orEmpty()}"
    }
    flow.bottlenecks?.let { bottlenecks ->
        if (bottlenecks.isEmpty()) {
            p { +message("flow.bottlenecks.none") }
        } else {
            cardTable(message("flow.bottlenecks")) {
                thead { tr { for (column in listOf("state", "count", "median", "max", "oldest")) th(ThScope.col) { +message("flow.column.$column") } } }
                tbody {
                    for (row in bottlenecks) {
                        tr {
                            td {
                                +if (row.nearFinal) message("dashboard.nearFinal", row.state) else row.state
                                if (row.bottleneck) {
                                    +" · "
                                    strong { +message("flow.bottleneck") }
                                }
                            }
                            td { +"${row.count}" }
                            td { +days(row.medianDays) }
                            td { +days(row.maxDays) }
                            td { item(row.oldest) }
                        }
                    }
                }
            }
        }
    }
    flow.stuck?.let { stuck ->
        if (stuck.total == 0) {
            p { +message("flow.stuck.none") }
            return@let
        }
        fun threshold(value: Double?) = value?.let { " (${days(it)})" }.orEmpty()
        val counts = stuck.counts.values.map { "$it" }
        p {
            +message("flow.stuck.counts", counts[0], threshold(delivery.days), counts[1], threshold(delivery.medianDays), counts[2])
            if (stuck.total > stuck.rows.size) +" ${message("flow.stuck.listed", "${stuck.rows.size}", "${stuck.total}")}"
        }
        cardTable(message("flow.stuck")) {
            val days = flow.remaining.isNotEmpty()
            thead { tr { for (column in listOf("item", "state", "milestone", "age", "level") + if (days) listOf("first", "second") else emptyList()) th(ThScope.col) { +message("flow.column.$column") } } }
            tbody {
                for (row in stuck.rows) {
                    tr {
                        td { item(row.item) }
                        td { +row.state }
                        td { +row.release.orEmpty() }
                        td { +days(row.ageDays) }
                        td { +message("flow.level.${row.level.name.lowercase()}") }
                        if (days) for (day in flow.remaining[row.item].let { time -> listOf(time?.first, time?.second) }) td {
                            if (row.item in flow.remaining) +(day?.toString() ?: message("remaining.beyond", AHEAD))
                        }
                    }
                }
            }
        }
        flow.learned?.takeIf { it.refused || flow.remaining.isNotEmpty() }?.let { stuckDays(it) }
    }
}
