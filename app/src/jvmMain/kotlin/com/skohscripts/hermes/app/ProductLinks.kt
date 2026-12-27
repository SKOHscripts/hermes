package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.product.LinkKind
import com.skohscripts.hermes.core.product.References
import com.skohscripts.hermes.core.product.itemLinks
import com.skohscripts.hermes.core.product.placeOf
import com.skohscripts.hermes.core.profile.DeliveryTrackerSettings
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.storage.LocalStore

/** The setting of a project that says why its tracker refused its links, empty when the last refresh read them (storage R34). */
private const val LINKS_FAILURE = "links.failure"

/** Whether the tracker takes part in the links with other projects (product R18, R48): only in a product of several. */
internal val Reached.takesLinks: Boolean get() = name != null && Part.LINKS in profile.deliveryTracker.parts

/** What tells the work items of the [product] from the others: where the project of each tracker stands, as far as HERMES knows (product R18). */
private fun LocalStore.references(product: List<Reached>) =
    References(product.mapNotNull { one -> one.profile.deliveryTracker.let { placeOf(it, workItemAddress(it.apiUrl, it.project)) } })

/** Keeps what a refresh [read] of the links of the tracker [of] of the [product] (storage R34); nothing when it did not ask for them. */
internal fun LocalStore.keepLinks(of: Reached, read: ProjectRead, product: List<Reached>) {
    val links = read.links ?: return
    val settings = of.profile.deliveryTracker
    val numbers = read.items.map { it.number }.toSet()
    // A tracker that refuses them leaves the last ones; the mentions come from what it did give.
    val last = if (links.failure == null) emptyList() else itemLinks(settings.apiUrl, settings.project).filter { it.kind != LinkKind.MENTION && it.number in numbers }
    val comments = (read.comments as? CommentsRead.Read)?.recent.orEmpty()
    replaceItemLinks(settings.apiUrl, settings.project, last + itemLinks(links.native, read.items, comments, of.profile, references(product)))
    saveSetting(settings.apiUrl, settings.project, LINKS_FAILURE, links.failure.orEmpty())
}

/** Why the last refresh could not read the links of the tracker, `null` when it could (storage R34). */
internal fun LocalStore.linksFailure(settings: DeliveryTrackerSettings): String? = setting(settings.apiUrl, settings.project, LINKS_FAILURE)?.ifEmpty { null }
