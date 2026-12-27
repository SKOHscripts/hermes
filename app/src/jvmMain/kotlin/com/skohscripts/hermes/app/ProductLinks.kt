package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.dependencies.BlockerStatus
import com.skohscripts.hermes.core.product.FarItem
import com.skohscripts.hermes.core.product.FarReader
import com.skohscripts.hermes.core.product.LinkKind
import com.skohscripts.hermes.core.product.LinkedTracker
import com.skohscripts.hermes.core.product.References
import com.skohscripts.hermes.core.product.TrackerLinks
import com.skohscripts.hermes.core.product.crossLinks
import com.skohscripts.hermes.core.product.itemLinks
import com.skohscripts.hermes.core.product.placeOf
import com.skohscripts.hermes.core.profile.DeliveryTrackerSettings
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.providers.requestLink
import com.skohscripts.hermes.providers.workItemLink
import com.skohscripts.hermes.storage.LocalStore
import kotlinx.html.FlowContent
import kotlinx.html.FlowOrPhrasingContent
import kotlinx.html.p
import kotlinx.html.span

/** The setting of a project that says why its tracker refused its links, empty when the last refresh read them (storage R34). */
private const val LINKS_FAILURE = "links.failure"

/** Whether the tracker takes part in the links with other projects (product R18, R48): only in a product of several. */
internal val Reached.takesLinks: Boolean get() = name != null && Part.LINKS in profile.deliveryTracker.parts

/** What tells the work items of the [product] from the others: where the project of each tracker stands, as far as HERMES knows (product R18). */
private fun LocalStore.references(product: List<Profile>) =
    References(product.mapNotNull { one -> one.deliveryTracker.let { placeOf(it, workItemAddress(it.apiUrl, it.project)) } })

/**
 * What reads the work items of other projects in the texts of the tracker of [one], of the [product], or of its learning [source] (product
 * R18); `null` with one tracker (R2).
 */
internal fun LocalStore.farReader(product: List<Profile>, one: Profile, source: String? = null): FarReader? {
    if (product.size < 2) return null
    val own = if (source == null) one else one.copy(deliveryTracker = one.deliveryTracker.copy(name = source, project = source))
    return references(if (source == null) product else product + own).reader(own)
}

/** Keeps what a refresh [read] of the links of the tracker [of] of the [product] (storage R34); nothing when it did not ask for them. */
internal fun LocalStore.keepLinks(of: Reached, read: ProjectRead, product: List<Reached>) {
    val links = read.links ?: return
    val settings = of.profile.deliveryTracker
    val numbers = read.items.map { it.number }.toSet()
    // A tracker that refuses them leaves the last ones; the mentions come from what it did give.
    val last = if (links.failure == null) emptyList() else itemLinks(settings.apiUrl, settings.project).filter { it.kind != LinkKind.MENTION && it.number in numbers }
    val comments = (read.comments as? CommentsRead.Read)?.recent.orEmpty()
    // First: the insights read it again as soon as the links have changed (insights R6).
    saveSetting(settings.apiUrl, settings.project, LINKS_FAILURE, links.failure.orEmpty())
    replaceItemLinks(settings.apiUrl, settings.project, last + itemLinks(links.native, read.items, comments, of.profile, references(product.map { it.profile })))
}

/** Why the last refresh could not read the links of the tracker, `null` when it could (storage R34). */
internal fun LocalStore.linksFailure(settings: DeliveryTrackerSettings): String? = setting(settings.apiUrl, settings.project, LINKS_FAILURE)?.ifEmpty { null }

/** Whether the last refresh read the links that the tracker holds (storage R34): not so before the first one that asked for them. */
internal fun LocalStore.linksRead(settings: DeliveryTrackerSettings): Boolean = setting(settings.apiUrl, settings.project, LINKS_FAILURE) == ""

/**
 * What the cached work items of each tracker of the [product] have with those of other projects (product R18 to R20); nothing with one
 * tracker (R2). [read] holds those that the caller has already taken from the cache.
 */
internal fun LocalStore.linksOf(product: List<Reached>, read: Map<Reached, List<WorkItem>> = emptyMap()): Map<Reached, TrackerLinks> {
    if (product.size < 2) return emptyMap()
    val links = crossLinks(product.map { one ->
        val settings = one.profile.deliveryTracker
        LinkedTracker(one.profile, settings.workItemLink, one.profile.requestLink, read[one] ?: workItemsOf(one), itemLinks(settings.apiUrl, settings.project))
    })
    return product.associateWith { links.getValue(it.profile.deliveryTracker.name) }
}

/** A work item of another project (product R18, R19): its name in the product, or its address and its title outside, linked in the [linkStyle] that a copy keeps. */
internal fun FlowOrPhrasingContent.far(item: FarItem, titled: Boolean = item.ref == null, linkStyle: String? = null) {
    if (item.name.isEmpty()) {
        +message("elsewhere.hidden")
        return
    }
    linked(item.name, item.address, linkStyle)
    if (titled && item.title.isNotEmpty()) +" ${item.title}"
    if (titled && item.status == BlockerStatus.CLOSED) +" ${message("elsewhere.closed")}"
}

/** A blocker of another project, which says that its state is unknown (product R18, R19). */
internal fun FlowOrPhrasingContent.farBlocker(item: FarItem, linkStyle: String? = null) {
    far(item, linkStyle = linkStyle)
    if (item.status == BlockerStatus.UNREAD && item.name.isNotEmpty()) +" ${message(if (item.ref == null) "elsewhere.stateUnknown" else "dependencyPanel.unread")}"
}

/** The [items], separated by commas. */
internal fun FlowOrPhrasingContent.farItems(items: List<FarItem>) = items.forEachIndexed { index, item ->
    if (index > 0) +", "
    far(item)
}

/** What stopped the last reading of the links of the [tracker] of that name (product R18). */
internal fun FlowContent.linksFailure(failure: String, tracker: String?) = p {
    span(MONO) { +tracker.orEmpty() }
    +" "
    chip(message("elsewhere.unread"), "watch")
    +" "
    +message("elsewhere.failure", failure)
}
