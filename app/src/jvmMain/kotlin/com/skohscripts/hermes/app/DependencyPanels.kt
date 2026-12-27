package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.dependencies.BlockedItem
import com.skohscripts.hermes.core.dependencies.BlockerStatus
import com.skohscripts.hermes.core.dependencies.DependencyItem
import com.skohscripts.hermes.core.dependencies.ThemeOrder
import com.skohscripts.hermes.core.dependencies.VersionInversion
import com.skohscripts.hermes.core.dependencies.blockedItems
import com.skohscripts.hermes.core.dependencies.declaredBlockers
import com.skohscripts.hermes.core.dependencies.sectionFormat
import com.skohscripts.hermes.core.dependencies.themeDependencyOrder
import com.skohscripts.hermes.core.dependencies.versionInversions
import com.skohscripts.hermes.core.product.FarItem
import com.skohscripts.hermes.core.product.ItemRef
import com.skohscripts.hermes.core.product.TrackerLinks
import com.skohscripts.hermes.core.profile.DependencySettings
import kotlinx.html.FlowContent
import kotlinx.html.ThScope
import kotlinx.html.a
import kotlinx.html.caption
import kotlinx.html.h2
import kotlinx.html.h3
import kotlinx.html.li
import kotlinx.html.ol
import kotlinx.html.p
import kotlinx.html.table
import kotlinx.html.tbody
import kotlinx.html.td
import kotlinx.html.th
import kotlinx.html.thead
import kotlinx.html.tr

/**
 * What the panels of the dependencies show of the cached work items of the project (dependencies R37 to R39): the open
 * items that declare a blocker, the order of the themes and the releases out of order, with the [items] by number and
 * the [themes] of each one, none when the profile names no theme labels.
 */
internal class DependencyPanels(
    val settings: DependencySettings,
    val items: Map<Long, WorkItem>,
    val themes: Map<Long, List<String>>,
    val blocked: List<BlockedItem>,
    val themeOrder: ThemeOrder,
    val inversions: List<VersionInversion>,
    /** The name of their tracker, when the product has several (product R3). */
    val tracker: String? = null,
)

/** The panels of the [cached] work items, read through [settings], with their [links] in a product of several (product R18); `null` when the profile has no `dependencies` object. */
internal fun dependencyPanels(cached: List<WorkItem>, settings: DependencySettings?, workItemLink: Regex, requestLink: Regex, tracker: String? = null, links: TrackerLinks? = null): DependencyPanels? {
    if (settings == null) return null
    val format = settings.sectionFormat(workItemLink, requestLink)
    val items = cached.map { item ->
        val declared = links?.blockers?.get(item.number) ?: declaredBlockers(item.description, format)
        DependencyItem(item.number, item.state == WorkItemState.OPEN, item.labels, declared.workItems, declared.requests, declared.liftedRequests, release = item.milestone, elsewhere = declared.elsewhere)
    }
    val themes = settings.themes?.let { rule -> cached.associate { it.number to themeNames(it, rule.prefix, rule.separator) } }.orEmpty()
    return DependencyPanels(
        settings, cached.associateBy { it.number }, themes, blockedItems(items, settings.nearFinalStates),
        themeDependencyOrder(items, themes, settings.nearFinalStates), versionInversions(items), tracker,
    )
}

/** The alert of the releases out of order (dependencies R39): nothing while no open blocker has a later release. */
internal fun FlowContent.versionInversionAlert(panels: DependencyPanels) {
    if (panels.inversions.isEmpty()) return
    h2 {
        +message("inversions.heading", panels.inversions.size)
        ofTracker(panels.tracker)
    }
    p { +message("inversions.hint") }
    cardTable(message("inversions.heading", panels.inversions.size), captioned = false) {
        thead {
            tr {
                for (column in listOf("item", "release", "blocker", "blockerRelease")) th(ThScope.col) { +message("inversions.column.$column") }
            }
        }
        tbody {
            for (row in panels.inversions) {
                tr {
                    td { titled(panels, row.item) }
                    td { +row.release }
                    td { titled(panels, row.blocker) }
                    td { +row.blockerRelease }
                }
            }
        }
    }
}

/**
 * The folded panel of the dependencies (dependencies R37, R38), with a block for each tracker (product R43): nothing while
 * no open item declares a blocker; the order of the themes only [withOrder], on the page of the themes.
 */
internal fun FlowContent.dependencyPanel(all: List<DependencyPanels>, withOrder: Boolean) {
    val blocked = all.filter { it.blocked.isNotEmpty() }
    if (blocked.isEmpty()) return
    val holds = listOfNotNull(
        message("dependencyPanel.blocked", blocked.sumOf { panels -> panels.blocked.count { it.active } }),
        message("dependencyPanel.cycle").takeIf { blocked.any { it.themeOrder.cycles.isNotEmpty() } },
    )
    fold("dependencies", message("dependencyPanel.heading"), holds.joinToString(" · ")) {
        for (panels in blocked) {
            trackerHeading(panels.tracker)
            dependenciesOf(panels, withOrder)
        }
    }
}

private fun FlowContent.dependenciesOf(panels: DependencyPanels, withOrder: Boolean) {
    val order = panels.themeOrder
    val withThemes = panels.settings.themes != null
    p { +message(if (panels.tracker == null) "dependencyPanel.hint" else "dependencyPanel.hint.links", panels.settings.headings.first()) }
    if (order.cycles.isNotEmpty()) p { +message("dependencyPanel.cycles", order.cycles.joinToString(", ")) }
    if (withOrder && order.order.isNotEmpty()) {
        h3 { +message("dependencyPanel.order") }
        p { +message("dependencyPanel.orderHint") }
        ol {
            for (theme in order.order) {
                li {
                    a(href = reportAddress(theme, panels.tracker)) { +theme }
                    order.blockingCount[theme]?.let { +" · ${message("dependencyPanel.blocks", it)}" }
                    order.blockedCount[theme]?.let { +" · ${message("dependencyPanel.waits", it)}" }
                }
            }
        }
    }
    cardTable(message("dependencyPanel.caption", panels.blocked.size)) {
        thead {
            tr {
                for (column in listOfNotNull("item", "title", "themes".takeIf { withThemes }, "blocking", "lifted", "since", "status")) {
                    th(ThScope.col) { +message("dependencyPanel.column.$column") }
                }
            }
        }
        tbody {
            for (row in panels.blocked) {
                val item = panels.items.getValue(row.item)
                tr {
                    td { linked("${ItemRef(panels.tracker, row.item)}", item.webUrl) }
                    td { +item.title }
                    if (withThemes) td { +panels.themes[row.item].orEmpty().joinToString(", ") }
                    td { blockers(panels, row.openBlockers, row.openElsewhere, row.requestBlockers) }
                    td { blockers(panels, row.liftedBlockers, row.liftedElsewhere, row.liftedRequests) }
                    td { +item.blockedSince?.take(10).orEmpty() }
                    // What needs attention is a chip, and the word is always there (application-theme R8).
                    td { if (row.active) chip(message("dependencyPanel.status.blocked"), "watch") else +message("dependencyPanel.status.free") }
                }
            }
        }
    }
}

/** A work item by its number, linked, then its title; a number the cache does not hold says so. */
private fun FlowContent.titled(panels: DependencyPanels, number: Long) {
    val item = panels.items[number]
    linked("${ItemRef(panels.tracker, number)}", item?.webUrl ?: panels.settings.workItemAddress?.replace("{id}", "$number"))
    +" ${item?.title ?: message("dependencyPanel.unread")}"
}

/** The [workItems], those [elsewhere] (product R18, R19), then the [requests] of one cell, each linked, separated by commas. */
private fun FlowContent.blockers(panels: DependencyPanels, workItems: List<Long>, elsewhere: List<FarItem>, requests: List<Long>) {
    var first = true
    fun separated(write: () -> Unit) {
        if (!first) +", "
        first = false
        write()
    }
    for (number in workItems) {
        separated {
            val item = panels.items[number]
            linked("${ItemRef(panels.tracker, number)}", item?.webUrl ?: panels.settings.workItemAddress?.replace("{id}", "$number"))
            if (item == null) +" ${message("dependencyPanel.unread")}"
        }
    }
    for (item in elsewhere) {
        separated {
            far(item)
            if (item.status == BlockerStatus.UNREAD && item.name.isNotEmpty()) +" ${message(if (item.ref == null) "elsewhere.stateUnknown" else "dependencyPanel.unread")}"
        }
    }
    for (request in requests) separated { linked(message("history.request", "$request"), panels.settings.requestAddress?.replace("{id}", "$request")) }
}
