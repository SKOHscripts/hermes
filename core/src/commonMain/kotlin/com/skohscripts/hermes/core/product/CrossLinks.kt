package com.skohscripts.hermes.core.product

import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.LinkedItem
import com.skohscripts.hermes.core.NativeLinks
import com.skohscripts.hermes.core.RecentComments
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.dependencies.BlockerStatus
import com.skohscripts.hermes.core.dependencies.DeclaredBlockers
import com.skohscripts.hermes.core.dependencies.DependencyItem
import com.skohscripts.hermes.core.dependencies.blockerStatus
import com.skohscripts.hermes.core.dependencies.declaredBlockers
import com.skohscripts.hermes.core.dependencies.sectionFormat
import com.skohscripts.hermes.core.guards.blockedBySection
import com.skohscripts.hermes.core.links.statusIsSolvable
import com.skohscripts.hermes.core.profile.DeliveryTrackerSettings
import com.skohscripts.hermes.core.profile.GITHUB
import com.skohscripts.hermes.core.profile.REDMINE
import com.skohscripts.hermes.core.profile.Part
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.writeLinks

/** What a link says of its work item (product R18 to R20); one that is [RELATED], by a native link, or a [MENTION] blocks nothing. */
enum class LinkKind { PARENT, BLOCKED_BY, BLOCKS, RELATED, MENTION }

/** Where the link that a person confirmed is written (product R24): as the native link of both work items, or as a line in the description of the second, which is the blocked one of a block. */
enum class LinkPlace { TRACKER, DESCRIPTION }

/** The tracker of one end of a link (product R24): its [profile], and what HERMES [can] do there. */
class LinkEnd(val profile: Profile, val can: Set<Capability>) {
    /** Whether a description may hold a line of HERMES: it is guarded by what `dependencies` says of the blocks there (providers R12). */
    internal val writesDescriptions: Boolean get() = can.writeLinks && Capability.DESCRIPTION_WRITES in can && profile.dependencies != null

    /** Whether the two trackers are of one provider, at one address: a native link may join their work items. */
    infix fun joins(other: LinkEnd): Boolean {
        val (here, there) = profile.deliveryTracker to other.profile.deliveryTracker
        return here.provider == there.provider && here.apiUrl.trimEnd('/').equals(there.apiUrl.trimEnd('/'), ignoreCase = true) && Capability.LINKS in can && Capability.LINKS in other.can
    }
}

/** Where what was [said] of a work item of [one] to one of [other] can be written, the first choice first (product R24); nowhere when HERMES alone keeps it. */
fun linkPlaces(said: Said, one: LinkEnd, other: LinkEnd): List<LinkPlace> {
    val native = one joins other && one.can.writeLinks && other.can.writeLinks
    val related = LinkPlace.TRACKER.takeIf { native && Capability.RELATED_LINKS in one.can && Capability.RELATED_LINKS in other.can }
    return when (said) {
        Said.SAME_WORK -> listOfNotNull(related)
        Said.RELATED -> listOfNotNull(related ?: LinkPlace.DESCRIPTION.takeIf { other.writesDescriptions && one.profile.deliveryTracker.name != other.profile.deliveryTracker.name })
        Said.BLOCKS -> {
            // Without a section of blockers, nothing says what blocks a work item there (dependencies R47).
            val blocked = other.profile.dependencies?.takeIf { it.headings.isNotEmpty() } ?: return emptyList()
            listOfNotNull(
                LinkPlace.TRACKER.takeIf { native && blocked.nativeLinks },
                LinkPlace.DESCRIPTION.takeIf { other.writesDescriptions },
            )
        }
        Said.MOVED, Said.REFUSED -> emptyList()
    }
}

/**
 * A link of the work item [number] of a tracker, as a refresh keeps it (storage R34): the web address of the [other] end, empty when
 * the tracker hides it, with its [title] and its [state] when the tracker gives them.
 */
data class ItemLink(val number: Long, val kind: LinkKind, val other: String, val title: String = "", val state: WorkItemState? = null)

/**
 * A work item of another project than the one that names it (product R18, R19): its web [address], empty when the tracker hides it, its
 * [title] when one is known, its [status] as a blocker, and its name in the product, [ref], `null` outside.
 */
data class FarItem(
    val address: String, val title: String = "", val status: BlockerStatus = BlockerStatus.UNREAD, val ref: ItemRef? = null,
    /** Whether the text names the old number of a moved work item (product R18): what its row says is of the old one. */
    val followed: Boolean = false,
    /** Whether that move led back to the project of the text: a number of its own. */
    val mine: Boolean = false,
    /** Whether it is a request of a tracker that HERMES reads whole (product R77): its number says nothing to who waits for it. */
    val request: Boolean = false,
) {
    /** What the pages call it: `lib#7` in the product, its address outside. */
    val name: String get() = ref?.toString() ?: address

    /** Two references with the same key are one. */
    internal val key: Any get() = ref ?: keyOf(address)

    /** Its reference as the providers write it, from its address: `group/lib#7`. */
    internal val path: String get() = WHOLE.matchEntire(address)?.destructured?.let { (project, _, number) -> "${project.removeSuffix("/-").substringAfter("://").substringAfter('/')}#$number" } ?: address
}

/** What finds the work items of other projects in a text, each with the place of its reference. */
typealias FarReader = (text: String) -> List<Pair<IntRange, FarItem>>

/** Where the project of the tracker of that [name] stands on the web: `https://gitlab.example.org`, then `group/app`; a Redmine numbers its issues for the whole server, and has no path. */
class Place internal constructor(val name: String, internal val server: String, internal val path: String, internal val gitHub: Boolean) {
    /** The address of a request of a Redmine, its number in the first group; `null` for any other tracker. */
    internal val request: Regex? = if (path.isNotEmpty()) null else Regex("https?://${Regex.escape(server.substringAfter("://"))}/issues/(\\d+)(?!\\w)(?:[/?#][^\\s)|\\]]*)?", RegexOption.IGNORE_CASE)

    internal fun address(path: String, number: Long) = if (path.isEmpty()) "$server/issues/$number" else "$server/$path${if (gitHub) "" else "/-"}/issues/$number"

    /** The web address of its work item of that [number]. */
    fun address(number: Long): String = address(path, number)
}

/**
 * The place of the project of [settings] (product R18): where the web address of one of its work items, [webUrl], says it is, else where
 * the profile does; `null` for a project that the profile names by its number, before the first reading.
 */
fun placeOf(settings: DeliveryTrackerSettings, webUrl: String?): Place? {
    if (settings.provider == REDMINE) return Place(settings.name, settings.apiUrl.trimEnd('/'), "", gitHub = false)
    val gitHub = settings.provider == GITHUB
    // A GitLab may stand under a path: https://example.org/gitlab.
    val base = settings.apiUrl.trimEnd('/').let { if (gitHub) it.replace("://api.github.com", "://github.com").removeSuffix("/api/v3") else it.removeSuffix("/api/v4") }
    val project = webUrl?.let(WHOLE::matchEntire)?.groupValues?.get(1)?.removeSuffix("/-")
    val path = settings.project.takeIf { '/' in it }
        ?: project?.let { if (it.startsWith("$base/", ignoreCase = true)) it.drop(base.length + 1) else it.substringAfter("://").substringAfter('/') } ?: return null
    return Place(settings.name, if (project != null && project.endsWith("/$path", ignoreCase = true)) project.dropLast(path.length + 1) else base, path, gitHub)
}

/** A reference of a text to a work item of another project: its [range] in the text, the [address] it stands for and, in the product, its [ref]. */
class Reference internal constructor(val range: IntRange, val address: String, val ref: ItemRef?, val followed: Boolean = false, val mine: Boolean = false) {
    internal fun of(item: FarItem) = range to item.copy(followed = followed, mine = mine)
}

/** What tells the work items that a product holds, at its [places], from those that it does not. */
class References(private val places: List<Place>, private val moved: Map<ItemRef, String> = emptyMap()) {
    /** The address of what the work item at [address] became, over every move known (product R18); [address] itself when it did not move. */
    fun follow(address: String): String {
        var last = address
        val seen = mutableSetOf<ItemRef>()
        while (true) {
            val ref = at(last) ?: return last
            if (!seen.add(ref)) return last
            last = moved[ref] ?: return last
        }
    }

    /** The places of the requests that are read whole (product R77). */
    private val requests = places.filter { it.request != null }

    /** The address of the request of that [number] of the product, `null` when it follows none. */
    internal fun request(number: Long): String? = requests.firstOrNull()?.address(number)

    /** The work item of the product at the web [address], `null` for one outside. */
    fun at(address: String): ItemRef? {
        for (place in requests) place.request!!.matchEntire(address)?.let { return it.groupValues[1].toLongOrNull()?.let { number -> ItemRef(place.name, number) } }
        val (project, _, number) = WHOLE.matchEntire(address)?.destructured ?: return null
        val place = places.firstOrNull { "${it.server}/${it.path}".equals(project.removeSuffix("/-"), ignoreCase = true) } ?: return null
        return number.toLongOrNull()?.let { ItemRef(place.name, it) }
    }

    /**
     * The work items of other projects that [text] names, a text of the tracker of [profile] (product R18 to R20): by a web address, or as
     * their provider writes them, `group/lib#7`, and the requests that are read whole, by their address (R77). An address of the request tracker that
     * is not followed names a request, and is left to the text.
     */
    fun inText(text: String, profile: Profile): List<Reference> = requests.filter { it.name != profile.deliveryTracker.name }.flatMap { place ->
        if ("://" !in text) emptyList() else place.request!!.findAll(text).mapNotNull { match ->
            match.groupValues[1].toLongOrNull()?.let { Reference(match.range, place.address(it), ItemRef(place.name, it)) }
        }.toList()
    } + besidesRequests(text, profile)

    /** Those of [inText] that are no request: a section names these on the rows of their own, which every reader of the text takes as such (`dependencies.md` R45). */
    fun besidesRequests(text: String, profile: Profile): List<Reference> {
        // Most texts name nothing, and the patterns below take a tenth of a millisecond each: seconds for tens of thousands of work items (storage R38).
        if ("://" !in text && '#' !in text && '!' !in text) return emptyList()
        val own = places.firstOrNull { it.name == profile.deliveryTracker.name && it.request == null }
        val outside = listOfNotNull(profile.requestTracker?.apiUrl, profile.dependencies?.requestAddress?.substringBefore("{id}")).filter { "://" in it }
        val found = REFERENCE.findAll(text).mapNotNull { match ->
            val (project, kind, number, path, short) = match.destructured
            val written = if (path.isEmpty()) "$project/$kind/$number" else short.toLongOrNull()?.let { named(path, it, own) } ?: return@mapNotNull null
            val address = follow(written)
            val ref = at(address)
            val followed = address != written
            val mine = ref?.tracker == profile.deliveryTracker.name
            if (requests.any { it.name == ref?.tracker }) return@mapNotNull null
            when {
                ref != null -> Reference(match.range, address, ref, followed, mine).takeIf { !mine || followed }
                // Until its own project is known, an address may be one of its own.
                !followed && (own == null || outside.any { address.startsWith(it, ignoreCase = true) }) -> null
                else -> Reference(match.range, address, null, followed)
            }
        }.toList()
        return own?.let { found + movedNumbers(text, it, found) }?.sortedBy { it.range.first } ?: found
    }

    /** The numbers of [own] that moved, written alone, `#12`, outside what [found] read and outside the text of a link, which is the link's. */
    private fun movedNumbers(text: String, own: Place, found: List<Reference>): List<Reference> {
        if (moved.keys.none { it.tracker == own.name }) return emptyList()
        val taken = found.map { it.range } + MARKDOWN_LINK.findAll(text).map { it.range }
        return SHORT_REFERENCE.findAll(text).mapNotNull { match ->
            val number = match.groupValues[1].toLongOrNull() ?: return@mapNotNull null
            if (ItemRef(own.name, number) !in moved || taken.any { match.range.first in it }) return@mapNotNull null
            val address = follow(own.address(own.path, number))
            val ref = at(address)
            Reference(match.range, address, ref, followed = true, mine = ref?.tracker == own.name)
        }.toList()
    }

    /** What reads the work items of other projects in the texts of the tracker of [profile], for what asks nothing of their state. */
    fun reader(profile: Profile): FarReader = { text -> besidesRequests(text, profile).map { it.of(FarItem(it.address, ref = it.ref)) } }

    /** The address of `path#number` in a text of [own]: on the same server first, then at the one other place of that path, else outside. */
    private fun named(path: String, number: Long, own: Place?): String? {
        val beside = places.filter { it.server.equals(own?.server, ignoreCase = true) }
        if ('/' !in path) {
            // GitLab leaves out the group of a project of the same group.
            val whole = own?.takeUnless { it.gitHub }?.let { "${it.path.substringBeforeLast('/')}/$path" }
            val there = beside.firstOrNull { it.path.equals(whole, ignoreCase = true) }
            // One outside the product too, but "cf.#3": its number is one of the project of the text.
            return there?.address(there.path, number) ?: whole?.takeIf { path.last() !in ".-" }?.let { own.address(it, number) }
        }
        val there = beside.firstOrNull { it.path.equals(path, ignoreCase = true) } ?: places.filter { it.path.equals(path, ignoreCase = true) }.singleOrNull()
        return there?.address(there.path, number) ?: own?.address(path, number)
    }
}

/**
 * Those of the [moves] that a tracker tells, by number, which take a work item out of its [items] (product R11): one closed, or no longer
 * listed, whose destination is a work item of the product.
 */
fun movedAway(items: List<WorkItem>, moves: Map<Long, String>, references: References): Map<Long, String> {
    val open = items.filter { it.state == WorkItemState.OPEN }.map { it.number }.toSet()
    return moves.filter { (number, to) -> number !in open && references.at(to) != null }
}

/**
 * What a refresh keeps of the links of the tracker of [profile] (storage R34): the [native] ones of its cached [items], a parent of its own
 * project left to the hierarchy; then the work items of the other trackers that their descriptions mention, outside the blocked-by section,
 * or their [comments] (product R20). The requests that a section [declares] are kept as mentions too when the product reads them whole (R77): that is
 * how the pages know which ones to read (storage R38).
 */
fun itemLinks(
    native: List<NativeLinks>, items: List<WorkItem>, comments: Map<Long, RecentComments>, profile: Profile, references: References, declares: (WorkItem) -> List<Long> = { emptyList() },
): List<ItemLink> {
    val cached = items.map { it.number }.toSet()
    val given = native.filter { it.number in cached }.flatMap { links ->
        fun tracker(other: LinkedItem) = references.at(references.follow(other.url))?.tracker
        val parent = links.parent?.takeIf { tracker(it) != profile.deliveryTracker.name }
        // Shown as a mention is: between two trackers of the product only (product R20).
        val related = links.relatesTo.filter { other -> tracker(other).let { it != null && it != profile.deliveryTracker.name } }
        links.copy(parent = parent, relatesTo = related).kept()
    }
    val mentions = items.flatMap { item ->
        // Requests read whole keep what their section names too: the pages read them by what is kept here (storage R38).
        val section = if (profile.deliveryTracker.followed) null else blockedBySection(item.description, profile.dependencies?.headings.orEmpty())
        val description = if (section == null) item.description else item.description.removeRange(section)
        (listOf(description) + comments[item.number]?.comments.orEmpty().map { it.body }).flatMap { references.inText(it, profile) }
            .filter { it.ref != null }.map { ItemLink(item.number, LinkKind.MENTION, it.address) } +
            (if (section == null || references.request(0) == null) emptyList() else declares(item).map { ItemLink(item.number, LinkKind.MENTION, references.request(it)!!) })
    }
    return (given + mentions).distinctBy { Triple(it.number, it.kind, keyOf(it.other)) }
}

/** These links as the store keeps them (storage R34). */
fun NativeLinks.kept(): List<ItemLink> = listOf(LinkKind.PARENT to listOfNotNull(parent), LinkKind.BLOCKED_BY to blockedBy, LinkKind.BLOCKS to blocks, LinkKind.RELATED to relatesTo)
    .flatMap { (kind, others) -> others.map { ItemLink(number, kind, it.url, it.title, it.state) } }

/** What [kept] made of the native links of several work items, without their parents, which the hierarchy holds. */
fun List<ItemLink>.native(): List<NativeLinks> = groupBy { it.number }.map { (number, all) ->
    fun of(kind: LinkKind) = all.filter { it.kind == kind }.map { LinkedItem(it.other, it.title, it.state) }
    NativeLinks(number, blockedBy = of(LinkKind.BLOCKED_BY), blocks = of(LinkKind.BLOCKS), relatesTo = of(LinkKind.RELATED))
}.filterNot { it.isEmpty }

/** A tracker of a product as its links are read (product R18): the way its texts name a work item and a request, its cached [items], and the [links] kept. */
class LinkedTracker(
    val profile: Profile, val workItemLink: Regex, val requestLink: Regex, val items: List<WorkItem>, links: List<ItemLink>,
    /** Where its moved work items went, by number (product R11): read whether or not it takes part in the links. */
    val moved: Map<Long, String> = emptyMap(),
) {
    internal val name = profile.deliveryTracker.name
    /** Whether it takes part in the links (product R48): without it, nothing is said of them but what a section declares. */
    internal val takesPart = Part.LINKS in profile.deliveryTracker.parts
    internal val links = if (takesPart) links else emptyList()
    /** Whether the profile names the section that holds the blockers: without it, nothing says what blocks a work item (dependencies R47). */
    internal val readsBlockers = !profile.dependencies?.headings.isNullOrEmpty()
}

/** What the work items of one tracker of a product have with those of other projects (product R18 to R20), by number. */
class TrackerLinks internal constructor(
    /** Reads the blockers of other projects in a blocked-by section of this tracker. */
    val reader: FarReader,
    /** What blocks each work item: what its section declares, and its native links. */
    val blockers: Map<Long, DeclaredBlockers>,
    /** The blockers of other projects that the native links give: a section may not name them. */
    val native: Map<Long, List<FarItem>>,
    /** The open work items of other trackers that each one still blocks. */
    val blocks: Map<Long, List<FarItem>>,
    val parents: Map<Long, FarItem>,
    val mentions: Map<Long, List<FarItem>>,
    /** The numbers that moved out of this tracker: a native link to one is not mirrored. */
    val moved: Set<Long> = emptySet(),
    /** Those that a person confirmed as the same work as each one, itself included, the first one opened first (product R25). */
    val same: Map<Long, List<FarItem>> = emptyMap(),
)

/** The links between the [trackers] of a product and with what is outside (product R18 to R20), by the name of each, and the work items that are the [same] work (product R25). */
fun crossLinks(trackers: List<LinkedTracker>, same: List<Set<ItemRef>> = emptyList()): Map<String, TrackerLinks> {
    val references = References(
        trackers.mapNotNull { one -> placeOf(one.profile.deliveryTracker, one.items.firstOrNull { it.webUrl.isNotEmpty() }?.webUrl) },
        trackers.flatMap { one -> one.moved.map { (number, to) -> ItemRef(one.name, number) to to } }.toMap(),
    )
    val items = trackers.flatMap { one ->
        val nearFinal = one.profile.dependencies?.nearFinalStates.orEmpty()
        one.items.map { item ->
            val ref = ItemRef(one.name, item.number)
            ref to FarItem(item.webUrl, item.title, blockerStatus(DependencyItem(item.number, item.state == WorkItemState.OPEN, item.labels), nearFinal), ref, request = one.profile.deliveryTracker.followed)
        }
    }.toMap()
    // What the links say of a work item that no cache holds.
    val said = trackers.flatMap { it.links }.filter { it.kind != LinkKind.MENTION }.associateBy { keyOf(it.other) }
    fun far(written: String): FarItem {
        // The state is that of what it became, never that of the old one, which is closed.
        val address = references.follow(written)
        val ref = references.at(address)
        val status = when (said[keyOf(address)]?.state) {
            null -> BlockerStatus.UNREAD
            WorkItemState.OPEN -> BlockerStatus.OPEN
            WorkItemState.CLOSED -> BlockerStatus.CLOSED
        }
        // An item cached by an old version has no address: the link gives it.
        return items[ref]?.let { it.copy(address = it.address.ifEmpty { address }) } ?: FarItem(address, said[keyOf(address)]?.title.orEmpty(), status, ref)
    }

    // The native links, those that the other end alone says included.
    val native = mutableMapOf<ItemRef, MutableList<FarItem>>()
    for (one in trackers) for (link in one.links) {
        val here = items[ItemRef(one.name, link.number)] ?: continue
        if (link.kind == LinkKind.BLOCKED_BY) native.getOrPut(here.ref!!, ::mutableListOf) += far(link.other)
        if (link.kind == LinkKind.BLOCKS) references.at(references.follow(link.other))?.let { native.getOrPut(it, ::mutableListOf) += here }
    }
    val reading = trackers.filter { it.readsBlockers }.map { it.name }
    native.keys.removeAll { it.tracker !in reading }
    val readers = trackers.associate { one -> one.name to fun(text: String) = references.besidesRequests(text, one.profile).map { it.of(far(it.address)) } }
    val labels = trackers.filter { it.profile.deliveryTracker.followed }.associate { one -> one.name to one.items.associate { it.number to it.labels } }

    /**
     * What a section of [one] [declared], with the requests that HERMES holds as the work items that they are: one blocker, whichever way it is reached
     * (product R77). One that its row, or its status, says to be solved blocks no more, as for the run (dependencies R6).
     */
    fun whole(one: LinkedTracker, declared: DeclaredBlockers): DeclaredBlockers {
        val asked = one.profile.requestTracker?.takeIf { declared.requests.isNotEmpty() } ?: return declared
        val name = trackers.firstOrNull { it !== one && it.name in labels && it.profile.deliveryTracker.apiUrl == asked.apiUrl }?.name ?: return declared
        val held = declared.requests.mapNotNull { number -> items[ItemRef(name, number)]?.let { number to it } }.toMap().ifEmpty { return declared }
        val lifted = held.keys.filter { number ->
            number in declared.liftedRequests || labels.getValue(name)[number].orEmpty().any { it.startsWith(STATUS) && statusIsSolvable(it.removePrefix(STATUS), asked.solvableStatuses) }
        }
        return declared.copy(
            requests = declared.requests - held.keys, liftedRequests = declared.liftedRequests - held.keys,
            elsewhere = declared.elsewhere + held.map { (number, item) -> if (number in lifted && !item.status.lifted) item.copy(status = BlockerStatus.DEVELOPMENT_FINISHED) else item },
        )
    }
    val blockers = trackers.associate { one ->
        val format = one.profile.dependencies?.sectionFormat(one.workItemLink, one.requestLink, readers.getValue(one.name))
        one.name to one.items.associate { item ->
            val declared = whole(one, format?.let { declaredBlockers(item.description, it) } ?: DeclaredBlockers(emptyList(), emptyList(), emptyList()))
            val (own, other) = native[ItemRef(one.name, item.number)].orEmpty().partition { it.ref?.tracker == one.name }
            item.number to if (own.isEmpty() && other.isEmpty()) declared else
                declared.copy(workItems = (declared.workItems + own.map { it.ref!!.number }).distinct(), elsewhere = (declared.elsewhere + other).distinctBy { it.key })
        }
    }

    val blocks = mutableMapOf<ItemRef, MutableList<FarItem>>()
    val parents = mutableMapOf<ItemRef, FarItem>()
    // The work items that something more than a mention ties, both ways.
    val tied = mutableSetOf<Pair<ItemRef, ItemRef>>()
    fun tie(one: ItemRef, other: ItemRef?) {
        if (other != null) tied += listOf(one to other, other to one)
    }
    for (one in trackers) {
        for (link in one.links.filter { it.kind == LinkKind.PARENT }) {
            val here = ItemRef(one.name, link.number)
            val parent = far(link.other).takeIf { it.ref?.tracker != one.name && here in items } ?: continue
            parents[here] = parent
            tie(here, parent.ref)
        }
        for (item in one.items) for (blocker in blockers.getValue(one.name).getValue(item.number).elsewhere) {
            val here = ItemRef(one.name, item.number)
            tie(here, blocker.ref)
            if (item.state == WorkItemState.OPEN && blocker.ref != null && !blocker.status.lifted) blocks.getOrPut(blocker.ref, ::mutableListOf) += items.getValue(here)
        }
    }
    // The same work says more than a mention (product R25).
    for (work in same) for (one in work) for (other in work) tie(one, other)
    val mentions = mutableMapOf<ItemRef, MutableSet<FarItem>>()
    val takingPart = trackers.filter { it.takesPart }.map { it.name }
    for (one in trackers) for (link in one.links.filter { it.kind == LinkKind.MENTION || it.kind == LinkKind.RELATED }) {
        val here = items[ItemRef(one.name, link.number)] ?: continue
        // The cache tells a work item from what else its tracker numbers, such as a pull request.
        val there = items[references.at(references.follow(link.other))]?.takeIf { it.ref!!.tracker != one.name && it.ref.tracker in takingPart && (here.ref!! to it.ref) !in tied } ?: continue
        mentions.getOrPut(here.ref!!, ::mutableSetOf) += there
        mentions.getOrPut(there.ref!!, ::mutableSetOf) += here
    }

    val order = trackers.withIndex().associate { (index, one) -> one.name to index }
    val opened = trackers.flatMap { one -> one.items.map { ItemRef(one.name, it.number) to it.createdAt } }.toMap()
    val works = same.map { work -> work.filter { it in items }.sortedWith(compareBy({ opened[it] == null }, { opened[it] }, { order.getValue(it.tracker!!) }, { it.number })) }
        .filter { it.size > 1 }.flatMap { work -> work.map { it to work.map(items::getValue) } }.toMap()
    return trackers.associate { one ->
        fun <T> own(all: Map<ItemRef, T>): Map<Long, T> = all.filterKeys { it.tracker == one.name }.mapKeys { it.key.number }
        one.name to TrackerLinks(
            readers.getValue(one.name), blockers.getValue(one.name),
            own(native).mapValues { (_, all) -> all.filter { it.ref?.tracker != one.name }.distinctBy { it.key } }.filterValues { it.isNotEmpty() },
            own(blocks).mapValues { (_, all) -> all.distinct() }, own(parents),
            own(mentions).mapValues { (_, all) -> all.sortedWith(compareBy({ order.getValue(it.ref!!.tracker!!) }, { it.ref!!.number })) },
            one.moved.keys, own(works),
        )
    }
}

/** How the label that holds the status of an issue of Redmine starts (providers R58). */
const val STATUS = "status:"

/** The project of a web [address] and its number, whatever the form of the address; an address of another kind stands for itself. */
private fun keyOf(address: String): Any = WHOLE.matchEntire(address)?.destructured?.let { (project, _, number) -> project.removeSuffix("/-").lowercase() to number } ?: address

// The web address of a work item: that of its project, two segments at least, "/-" after them on a GitLab, then its number. What repeats is
// bounded, here and below, above the 22 names of the deepest GitLab project: anybody writes in a public project, and a long path would overflow the stack.
private const val ADDRESS = """(https?://[^\s/()<>\[\]"'|]+(?:(?:/[\w.~%+-]+){1,25}?/-|/[\w.~%+-]+/[\w.~%+-]+))/(issues|work_items)/(\d+)(?!\w)"""
private val WHOLE = Regex("""$ADDRESS(?:[/?#].*)?""", RegexOption.IGNORE_CASE)

// As `dependencies.md` R2 reads a number alone.
private val SHORT_REFERENCE = Regex("(?<![\\w#!])[#!](\\d+)\\b")
private val MARKDOWN_LINK = Regex("\\[[^\\]\n]{0,300}\\]\\([^)\\s]*\\)")

/** An address, with the Markdown link that leads to it, or `path#number` outside an address. */
private val REFERENCE = Regex("""(?:\[[^\]\n]{0,300}\]\()?$ADDRESS[^\s)|]*\)?|(?<![\w/.~%+#&-])([\w.-]+(?:/[\w.-]+){0,24})#(\d+)\b""", RegexOption.IGNORE_CASE)
