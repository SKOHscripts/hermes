package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.product.movedAway
import com.skohscripts.hermes.core.dependencies.BlockerStatus
import com.skohscripts.hermes.core.dependencies.declaredBlockers
import com.skohscripts.hermes.core.dependencies.sectionFormat
import com.skohscripts.hermes.core.product.AnsweredPair
import com.skohscripts.hermes.core.product.FarItem
import com.skohscripts.hermes.core.product.FarReader
import com.skohscripts.hermes.core.product.ItemAddress
import com.skohscripts.hermes.core.product.ItemLink
import com.skohscripts.hermes.core.product.ItemPair
import com.skohscripts.hermes.core.product.ItemRef
import com.skohscripts.hermes.core.product.LinkKind
import com.skohscripts.hermes.core.product.LinkedTracker
import com.skohscripts.hermes.core.product.References
import com.skohscripts.hermes.core.product.Said
import com.skohscripts.hermes.core.product.TrackerLinks
import com.skohscripts.hermes.core.product.crossLinks
import com.skohscripts.hermes.core.product.groupsOf
import com.skohscripts.hermes.core.product.itemLinks
import com.skohscripts.hermes.core.product.placeOf
import com.skohscripts.hermes.core.profile.DeliveryTrackerSettings
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.providers.requestLink
import com.skohscripts.hermes.providers.workItemLink
import com.skohscripts.hermes.storage.LocalStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.html.FlowContent
import kotlinx.html.FlowOrPhrasingContent
import kotlinx.html.p
import kotlinx.html.span

/** The setting of a project that says why its tracker refused its links, empty when the last refresh read them (storage R34). */
private const val LINKS_FAILURE = "links.failure"

/** Whether the tracker takes part in the links with other projects (product R18, R48): only in a product of several. */
internal val Reached.takesLinks: Boolean get() = name != null && Part.LINKS in profile.deliveryTracker.parts

/** What a person said of two work items of the product (product R23), whatever the cache holds of them: what [one] is for the [other], and the [day]. */
internal class Answer(val one: ItemRef, val other: ItemRef, private val kept: AnsweredPair) {
    val said: Said get() = kept.said
    val day: String get() = kept.day
    val pair: ItemPair get() = setOf(one, other)

    fun forget(store: LocalStore) = store.forgetProposalAnswer(kept.one, kept.other)
}

/** What a person said of the work items of the [product], the last answer last; nothing of those of a project that it does not list (product R70). */
internal fun LocalStore.answersOf(product: List<Profile>): List<Answer> {
    if (product.size < 2) return emptyList()
    val names = product.associate { one -> one.deliveryTracker.let { (it.apiUrl to it.project) to it.name } }
    fun ref(item: ItemAddress) = names[item.tracker to item.project]?.let { ItemRef(it, item.number) }
    return proposalAnswers().mapNotNull { kept -> ref(kept.one)?.let { one -> ref(kept.other)?.takeIf { it.tracker != one.tracker }?.let { Answer(one, it, kept) } } }
}

/** What a person said of two work items of one tracker, any of these [trackers] (machine-learning R30): the pages of the product leave it alone. */
internal fun LocalStore.answersWithin(trackers: List<Reached>): List<Answer> = proposalAnswers().mapNotNull { kept ->
    val of = trackers.firstOrNull { it.address(kept.one.number) == kept.one && it.address(kept.other.number) == kept.other }
    of?.let { Answer(it.ref(kept.one.number), it.ref(kept.other.number), kept) }
}

/** The work item of that [number], as the answers name it whatever the product calls its tracker. */
internal fun Reached.address(number: Long) = profile.deliveryTracker.let { ItemAddress(it.apiUrl, it.project, number) }

/** The groups that these answers say are the same work (product R25). */
internal val List<Answer>.same: List<Set<ItemRef>> get() = groupsOf(filter { it.said == Said.SAME_WORK }.map { it.pair })

/** The pairs that they say are something else, refused or not (product R21). */
internal val List<Answer>.apart: Set<ItemPair> get() = filter { it.said != Said.SAME_WORK }.map { it.pair }.toSet()

private fun LocalStore.addressOf(item: ItemRef, product: List<Profile>): String? =
    product.first { it.deliveryTracker.name == item.tracker }.deliveryTracker.let { placeOf(it, workItemAddress(it.apiUrl, it.project)) }?.address(item.number)

/** Where a person says that the work items of the project of [one] moved, by their old numbers (product R71). */
private fun LocalStore.saidMoves(one: Profile, product: List<Profile>): Map<Long, String> =
    answersOf(product).filter { it.said == Said.MOVED && it.one.tracker == one.deliveryTracker.name }.mapNotNull { answer -> addressOf(answer.other, product)?.let { answer.one.number to it } }.toMap()

/**
 * The cached [items] of the project of [one] as the pages and the figures read them: without the closed ones that a person says moved
 * (product R71). The cache keeps them, since the answer may be taken back and what HERMES writes rests on it.
 */
internal fun LocalStore.counted(items: List<WorkItem>, one: Profile, product: List<Profile>): List<WorkItem> {
    val said = saidMoves(one, product).ifEmpty { return items }
    val gone = movedAway(items, said, References(places(product)))
    return items.filter { it.number !in gone }
}

/** What tells the work items of the [product] from the others: where the project of each tracker stands, as far as HERMES knows (product R18), and with [answers] where a person says that one moved. */
private fun LocalStore.references(product: List<Profile>, answers: Boolean = false) = References(
    places(product),
    product.flatMap { one -> (kept(one.deliveryTracker) + if (answers) saidMoves(one, product) else emptyMap()).map { (number, to) -> ItemRef(one.deliveryTracker.name, number) to to } }.toMap(),
)

private fun LocalStore.places(product: List<Profile>) = product.mapNotNull { one -> one.deliveryTracker.let { placeOf(it, workItemAddress(it.apiUrl, it.project)) } }

/**
 * What reads the work items of other projects in the texts of the tracker of [one], of the [product], or of its learning [source] (product
 * R18); `null` with one tracker (R2).
 */
internal fun LocalStore.farReader(product: List<Profile>, one: Profile, source: String? = null): FarReader? {
    if (product.size < 2) return null
    val own = if (source == null) one else one.copy(deliveryTracker = one.deliveryTracker.copy(name = source, project = source))
    return references(if (source == null) product else product + own).reader(own)
}

/** The setting of a project of a product that keeps, by number, where its moved work items went (storage R34). */
private const val MOVED = "links.moved"

/** The moves last told of the project of [one], and with [answers] those that a person said, whose destination the [product] still holds (product R11). */
internal fun LocalStore.keptMoves(one: Profile, product: List<Profile>, answers: Boolean = false): Map<Long, String> {
    val references = References(places(product))
    return (kept(one.deliveryTracker) + if (answers) saidMoves(one, product) else emptyMap()).filterValues { references.at(it) != null }
}

private fun LocalStore.kept(settings: DeliveryTrackerSettings): Map<Long, String> =
    setting(settings.apiUrl, settings.project, MOVED)?.let { runCatching { Json.decodeFromString<Map<Long, String>>(it) }.getOrNull() }.orEmpty()

/** Where the work items of the project of [one] that moved to another tracker of the [product] are now, by their old numbers (product R11, R30). */
internal fun LocalStore.movedTo(one: Profile, product: List<Profile>): Map<Long, ItemRef> {
    val references = references(product, answers = true)
    return (kept(one.deliveryTracker) + saidMoves(one, product)).mapNotNull { (number, to) -> references.at(references.follow(to))?.let { number to it } }.toMap()
}

/** Those of the [items] of the project of [one] that the last moves told take out of it (product R11). */
internal fun LocalStore.movedAway(items: List<WorkItem>, one: Profile, product: List<Profile>): Map<Long, String> = movedAway(items, keptMoves(one, product), references(product))

/**
 * The work items of [items], those of the tracker [of] of the [product], that moved to a tracker of the product (product R11): as the
 * tracker says, else as it last said when it refuses or does not tell. One alone in its product is asked nothing (R2).
 */
internal suspend fun LocalStore.movedFrom(of: Reached, product: List<Profile>, patience: Patience, items: List<WorkItem>): Map<Long, String> {
    if (of.name == null) return emptyMap()
    val told = if (Capability.MOVED_ITEMS !in of.tracker.capabilities) null else try {
        patience.read { of.tracker.movedItems() }
    } catch (e: TrackerException) {
        null
    }
    return withContext(Dispatchers.IO) { movedAway(items, told ?: keptMoves(of.profile, product), references(product)) }
}

/** Keeps what a refresh [read] of the moves, of the names of the assignees and of the links of the tracker [of] of the [product] (storage R34); of the links, nothing when it did not ask for them. */
internal fun LocalStore.keepLinks(of: Reached, read: ProjectRead, product: List<Reached>) {
    val settings = of.profile.deliveryTracker
    if (of.name != null) saveRead(settings.apiUrl, settings.project, MOVED, Json.encodeToString(read.moved))
    keepNames(of, read.items)
    val links = read.links ?: return
    val numbers = read.items.map { it.number }.toSet()
    // A tracker that refuses them leaves the last ones; the mentions come from what it did give.
    val last = if (links.failure == null) emptyList() else itemLinks(settings.apiUrl, settings.project).filter { it.kind != LinkKind.MENTION && it.number in numbers }
    val comments = (read.comments as? CommentsRead.Read)?.recent.orEmpty()
    saveRead(settings.apiUrl, settings.project, LINKS_FAILURE, links.failure.orEmpty())
    val format = of.profile.dependencies?.sectionFormat(settings.workItemLink, of.profile.requestLink)
    val given = itemLinks(links.native, read.items, comments, of.profile, references(product.map { it.profile })) { item -> format?.let { declaredBlockers(item.description, it).requests }.orEmpty() }
    replaceItemLinks(settings.apiUrl, settings.project, last + given)
}

/** Why the last refresh could not read the links of the tracker, `null` when it could (storage R34). */
internal fun LocalStore.linksFailure(settings: DeliveryTrackerSettings): String? = setting(settings.apiUrl, settings.project, LINKS_FAILURE)?.ifEmpty { null }

/** Whether the last refresh read the links that the tracker holds (storage R34): not so before the first one that asked for them. */
internal fun LocalStore.linksRead(settings: DeliveryTrackerSettings): Boolean = setting(settings.apiUrl, settings.project, LINKS_FAILURE) == ""

/**
 * The pairs recorded on the page "Links" (product R77): a request of a tracker that the [product] reads whole, and a work item of the tracker of that
 * page. A person made them there: nothing proposes them again.
 */
internal fun LocalStore.recordedPairs(product: List<Profile>): List<Pair<ItemRef, ItemRef>> = product.flatMap { one ->
    val followed = product.firstOrNull { it.deliveryTracker.followed && it.deliveryTracker.apiUrl == one.requestTracker?.apiUrl } ?: return@flatMap emptyList()
    // A text that cannot be read stops the page "Links", which says so, and no other.
    val links = try { LinkStore(this, one.deliveryTracker).all() } catch (_: IllegalArgumentException) { emptyList() }
    links.flatMap { link -> link.workItems.map { ItemRef(followed.deliveryTracker.name, link.request) to ItemRef(one.deliveryTracker.name, it) } }
}

/**
 * Of the cached work items of [one], those that a link, whichever of the two ends holds it, an answer or a pair of the page "Links" ties to another
 * tracker of the [product], and those of these [numbers] (storage R38).
 */
internal fun LocalStore.tiedItems(one: Reached, product: List<Profile>, numbers: Set<Long> = emptySet()): List<WorkItem> {
    val settings = one.profile.deliveryTracker
    val references = references(product)
    fun there(link: ItemLink) = references.at(references.follow(link.other))
    // Those inside the tracker, a relation for example, tie nothing to another one: there may be thousands.
    val own = itemLinks(settings.apiUrl, settings.project).filter { there(it)?.tracker != one.name }.map { it.number }
    val others = product.map { it.deliveryTracker }.filter { it.name != one.name }.flatMap { itemLinks(it.apiUrl, it.project) }.mapNotNull(::there)
    val said = answersOf(product).flatMap { it.pair } + recordedPairs(product).map { it.first }
    return workItems(settings.apiUrl, settings.project, numbers + own + (others + said).filter { it.tracker == one.name }.map { it.number })
}

/**
 * The work items of each tracker of the [product] as a page that covers them all reads them: whole when a page lists them, else those alone that
 * something ties to another tracker, and the [named] ones (storage R38).
 */
internal fun LocalStore.itemsOf(product: List<Reached>, named: Set<ItemRef> = emptySet()): Map<Reached, List<WorkItem>> = product.associateWith { one ->
    if (one.isListed) workItemsOf(one) else one.counted(tiedItems(one, product.map { it.profile }, named.filter { it.tracker == one.name }.map { it.number }.toSet()))
}

/**
 * What the cached work items of each tracker of the [product] have with those of other projects (product R18 to R20); nothing with one
 * tracker (R2). [read] holds those that the caller has already taken from the cache. Without the [answers] of a person, known to HERMES
 * only, what is written in a tracker rests on what the trackers say (R71).
 */
internal fun LocalStore.linksOf(product: List<Reached>, read: Map<Reached, List<WorkItem>> = emptyMap(), answers: Boolean = true): Map<Reached, TrackerLinks> {
    if (product.size < 2) return emptyMap()
    val profiles = product.map { it.profile }
    val said = if (answers) answersOf(profiles) else emptyList()
    val recorded = if (answers) recordedPairs(profiles) else emptyList()
    val places = if (said.isEmpty() && recorded.isEmpty()) emptyMap() else places(profiles).associateBy { it.name }
    fun links(one: Reached) = said.filter { it.one.tracker == one.name }.mapNotNull { answer ->
        val kind = when (answer.said) {
            Said.BLOCKS -> LinkKind.BLOCKS
            Said.RELATED -> LinkKind.MENTION
            else -> null
        }
        kind?.let { places[answer.other.tracker]?.let { place -> ItemLink(answer.one.number, it, place.address(answer.other.number)) } }
    } + recorded.filter { it.first.tracker == one.name }.mapNotNull { (request, item) -> places[item.tracker]?.let { ItemLink(request.number, LinkKind.MENTION, it.address(item.number)) } }
    fun itemsOf(one: Reached): List<WorkItem> {
        read[one]?.takeIf { answers }?.let { return it }
        // Of a project that may be large, what the caller does not show is read by its number.
        val items = if (one.tracker.pages != null && (read.isNotEmpty() || !one.isListed)) tiedItems(one, profiles) else cachedItems(one)
        return if (answers) one.counted(items) else items
    }
    val links = crossLinks(product.map { one ->
        val settings = one.profile.deliveryTracker
        LinkedTracker(
            one.profile, settings.workItemLink, one.profile.requestLink, itemsOf(one), links(one) + itemLinks(settings.apiUrl, settings.project),
            keptMoves(one.profile, profiles, answers),
        )
    }, said.same)
    return product.associateWith { links.getValue(it.profile.deliveryTracker.name) }
}

/** Whether the text of [item], of the tracker of [one], names the work item [other] of another tracker of the [product], as a mention (product R20). */
internal fun LocalStore.mentions(one: Profile, item: WorkItem, other: ItemRef, product: List<Profile>): Boolean {
    val references = references(product)
    return itemLinks(emptyList(), listOf(item), emptyMap(), one, references).any { references.at(references.follow(it.other)) == other }
}

/** The links that the last readings gave between the work items of the [product], each as what the first is for the second: it blocks it, is related to it, which both are, or names it in its text (product R24). */
internal fun LocalStore.keptTies(product: List<Profile>): Set<Triple<ItemRef, LinkKind, ItemRef>> {
    val references = references(product)
    return product.flatMap { one ->
        itemLinks(one.deliveryTracker.apiUrl, one.deliveryTracker.project).flatMap { link ->
            val here = ItemRef(one.deliveryTracker.name, link.number)
            val there = references.at(references.follow(link.other))
            when {
                there == null -> emptyList()
                link.kind == LinkKind.BLOCKS -> listOf(Triple(here, LinkKind.BLOCKS, there))
                link.kind == LinkKind.BLOCKED_BY -> listOf(Triple(there, LinkKind.BLOCKS, here))
                link.kind == LinkKind.RELATED -> listOf(Triple(here, LinkKind.RELATED, there), Triple(there, LinkKind.RELATED, here))
                link.kind == LinkKind.MENTION -> listOf(Triple(here, LinkKind.MENTION, there))
                else -> emptyList()
            }
        }
    }.toSet()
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

/** A blocker of another project, which says that its state is unknown (product R18, R19), and what it asks when it is a request (R77). */
internal fun FlowOrPhrasingContent.farBlocker(item: FarItem, linkStyle: String? = null) {
    far(item, titled = item.ref == null || item.request, linkStyle)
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
