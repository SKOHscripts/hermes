package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.ItemPages
import com.skohscripts.hermes.core.NativeLinks
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.backlog.projectHierarchy
import com.skohscripts.hermes.core.HierarchyItem
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.dated
import com.skohscripts.hermes.core.product.ItemLink
import com.skohscripts.hermes.core.product.LinkKind
import com.skohscripts.hermes.core.product.kept
import com.skohscripts.hermes.core.product.native
import com.skohscripts.hermes.core.profile.DeliveryTrackerSettings
import com.skohscripts.hermes.storage.LocalStore
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** The settings of a project read page after page: how far its whole reading is, empty when none runs, where the next refresh begins, the day of the last whole reading, and whether the tracker counts other work items than the cache since (storage R38). */
private const val WHOLE = "pages.whole"
private const val PLACE = "pages.place"
private const val WHOLE_ON = "pages.whole.on"
private const val DIFFERS = "pages.differs"

/** The days after which a project is read whole again, and those when the tracker counts other work items than the cache: one was deleted there. */
private const val WHOLE_DAYS = 30L
private const val DIFFERS_DAYS = 7L

/** How many times in a row a whole reading waits as the tracker asks, without a page in between, before it stops like any other. */
private const val WAITS = 5
private const val UNSAID_WAIT = 60L

/** How far a whole reading is (storage R38): [read] out of [items], the [next] place, and whether it is [done], the refresh that takes what it read being still to come. */
internal data class WholeReading(val next: String? = null, val read: Int = 0, val items: Int = 0, val done: Boolean = false) {
    override fun toString() = "$done $read $items $next"

    companion object {
        /** What [toString] wrote. */
        fun parse(text: String): WholeReading = text.split(' ', limit = 4).let { (done, read, items, next) -> WholeReading(next, read.toInt(), items.toInt(), done.toBoolean()) }
    }
}

private fun LocalStore.text(settings: DeliveryTrackerSettings, key: String): String? = setting(settings.apiUrl, settings.project, key)?.ifEmpty { null }

/** The whole reading of the project that runs, waits or was cut, `null` when there is none. */
internal fun LocalStore.wholeReading(settings: DeliveryTrackerSettings): WholeReading? = text(settings, WHOLE)?.let(WholeReading::parse)

/** How far the first reading of the project is, as the text [key] says it; `null` once it was read, or when none began. */
internal fun LocalStore.firstReading(settings: DeliveryTrackerSettings, key: String = "refresh.whole"): String? =
    if (refreshedAt(settings.apiUrl, settings.project) != null) null else wholeReading(settings)?.let { message(key, it.read, it.items) }

/** Whether the project is to be read whole on [today]: never read, cut, read long ago, or holding what its tracker no longer has. */
internal fun LocalStore.wholeDue(settings: DeliveryTrackerSettings, today: LocalDate): Boolean {
    wholeReading(settings)?.let { return !it.done }
    if (refreshedAt(settings.apiUrl, settings.project) == null || text(settings, PLACE) == null) return true
    val days = text(settings, WHOLE_ON)?.let { ChronoUnit.DAYS.between(LocalDate.parse(it), today) } ?: return true
    return days >= if (text(settings, DIFFERS) != null) DIFFERS_DAYS else WHOLE_DAYS
}

/**
 * Reads the project whole from [pages], one page after the other from the place where the last reading stopped, each kept as soon as it is read
 * (storage R38). The cache stays as it is: the next refresh takes what was read. It waits as long as a busy tracker asks.
 */
internal suspend fun readWhole(pages: ItemPages, store: LocalStore, settings: DeliveryTrackerSettings, pause: suspend (seconds: Long) -> Unit) {
    var at = store.wholeReading(settings) ?: WholeReading().also { store.forgetPages(settings.apiUrl, settings.project) }
    var waits = 0
    while (!at.done) {
        val page = try {
            pages.page(at.next)
        } catch (e: TrackerException) {
            val limit = e.reason as? TrackerError.LimitReached
            if (limit == null || ++waits > WAITS) throw e
            pause(limit.seconds?.coerceAtLeast(1) ?: UNSAID_WAIT)
            continue
        }
        waits = 0
        // Counted at the first page: those that change meanwhile come again.
        val items = if (at.next == null) page.items.size + page.left else at.items
        at = WholeReading(page.next, maxOf(at.read, items - page.left), items, done = page.left == 0)
        store.transaction {
            store.savePage(settings.apiUrl, settings.project, page.items, page.parents, page.links.flatMap { it.kept() })
            store.saveSetting(settings.apiUrl, settings.project, WHOLE, "$at")
        }
    }
}

/** Where a refresh of a project read page after page begins (storage R38): the [items], the [parents] and the other native [links] that HERMES has, as they were at [place], from a [whole] reading that is done or from the cache. */
internal class Held(val items: List<WorkItem>, val parents: Map<Long, Long>, val links: List<ItemLink>, val place: String, val whole: Boolean)

/** What a refresh of the project adds the changes to; `null` before the end of its first reading. */
internal fun LocalStore.held(settings: DeliveryTrackerSettings): Held? {
    wholeReading(settings)?.takeIf { it.done }?.let { done -> return pagesRead(settings.apiUrl, settings.project).let { (items, parents, links) -> Held(items, parents, links, done.next!!, whole = true) } }
    if (refreshedAt(settings.apiUrl, settings.project) == null) return null
    val links = itemLinks(settings.apiUrl, settings.project).filter { it.kind != LinkKind.MENTION }
    return text(settings, PLACE)?.let { Held(workItems(settings.apiUrl, settings.project), hierarchy(settings)?.parents.orEmpty(), links, it, whole = false) }
}

/** What a refresh read page after page: the [place] where the next one begins, whether it ends a [whole] reading, and whether the tracker counts other work items than those it gave. */
internal class PagesRead(val place: String, val whole: Boolean, val differs: Boolean)

/** Reads from [pages] what changed since what is [held] was read, waiting as the tracker asks within [patience] (storage R38); [withLinks] as for any tracker. */
internal suspend fun readChanges(pages: ItemPages, held: Held, patience: Patience, withLinks: Boolean): ProjectRead {
    val items = held.items.associateByTo(mutableMapOf()) { it.number }
    val parents = held.parents.toMutableMap()
    val links = mutableMapOf<Long, NativeLinks?>()
    var place = held.place
    do {
        val page = patience.read { pages.page(place) }
        for (item in page.items) {
            items[item.number] = item
            parents.remove(item.number)
            links[item.number] = null
        }
        parents += page.parents
        links += page.links.associateBy { it.number }
        place = page.next
    } while (page.left > 0)
    val milestones = patience.read { pages.milestones(items.values.filter { it.milestone != null }.mapNotNull { it.projectId }.toSet()) }
    val count = patience.read { pages.count() }
    val all = items.values.sortedBy { it.number }.dated(milestones)
    val hierarchy = projectHierarchy(items.keys, all.map { HierarchyItem(it.number, parents[it.number], it.title, it.state, it.webUrl) }, emptyMap())
    // What a work item holds now says its links both ways: one that was taken away goes from the other end too.
    val changed = links.keys.mapNotNull { items[it]?.webUrl }.toSet()
    val native = held.links.filter { it.number !in links && it.other !in changed }.native() + links.values.filterNotNull()
    return ProjectRead(all, milestones, hierarchy, CommentsRead.None, if (withLinks) LinksRead(native) else null, pages = PagesRead(place, held.whole, count != items.size))
}

/** Keeps where the next refresh of the project begins, once what this one [read] is in the cache; what a whole reading kept beside it is forgotten. */
internal fun LocalStore.keepPlace(settings: DeliveryTrackerSettings, read: PagesRead) {
    fun save(key: String, value: String) = saveSetting(settings.apiUrl, settings.project, key, value)
    transaction {
        save(PLACE, read.place)
        save(DIFFERS, if (read.differs) "yes" else "")
        if (read.whole) {
            save(WHOLE_ON, "${dayOf(refreshedAt(settings.apiUrl, settings.project)!!)}")
            save(WHOLE, "")
            forgetPages(settings.apiUrl, settings.project)
        }
    }
}
