package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.Capability
import com.skohscripts.hermes.core.LinkType
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemChange
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.dependencies.DependencyItem
import com.skohscripts.hermes.core.dependencies.SectionFormat
import com.skohscripts.hermes.core.dependencies.blockerStatus
import com.skohscripts.hermes.core.dependencies.declaredBlockers
import com.skohscripts.hermes.core.dependencies.sectionFormat
import com.skohscripts.hermes.core.dependencies.withBlockerLine
import com.skohscripts.hermes.core.guards.Markers
import com.skohscripts.hermes.core.product.FarItem
import com.skohscripts.hermes.core.product.ItemLink
import com.skohscripts.hermes.core.product.ItemPair
import com.skohscripts.hermes.core.product.ItemRef
import com.skohscripts.hermes.core.product.LinkEnd
import com.skohscripts.hermes.core.product.LinkKind
import com.skohscripts.hermes.core.product.LinkPlace
import com.skohscripts.hermes.core.product.Said
import com.skohscripts.hermes.core.product.linkPlaces
import com.skohscripts.hermes.providers.requestLink
import com.skohscripts.hermes.providers.workItemLink
import com.skohscripts.hermes.storage.LocalStore
import java.util.concurrent.ConcurrentHashMap

/** What became of a link that a person confirmed, in [words]: [sent] to a tracker, [held] back by a dry run, or [failed]. */
internal class LinkOutcome(val words: String, val sent: Boolean = false, val held: Boolean = false, val failed: Boolean = false)

/** The place of a link between [one] and [other], "written in lib, app", or that HERMES alone knows it (product R24). */
internal fun placeWords(place: LinkPlace?, one: ItemRef, other: ItemRef): String =
    if (place == null) message("link.hermes") else if (place == LinkPlace.TRACKER && one.tracker == other.tracker) message("link.written.within") else message("link.written.$place", placeName(place, one, other))

/** What the button that writes, and the sentence on what stays, call that place. */
internal fun placeName(place: LinkPlace, one: ItemRef, other: ItemRef): String = if (place == LinkPlace.TRACKER) "${one.tracker}, ${other.tracker}" else "$other"

/** Writes the links that a person confirms between the trackers of a [product], one for each click, and tells where they stand (product R24). */
internal class ConfirmedLinks(private val product: List<Reached>, private val store: LocalStore) {
    /** The pairs whose native link a tracker refused, until HERMES stops (product § Decisions and pitfalls). */
    private val refused: MutableSet<ItemPair> = ConcurrentHashMap.newKeySet()

    private val profiles = product.map { it.profile }

    private fun of(item: ItemRef) = product.first { it.name == item.tracker }
    private fun end(item: ItemRef) = of(item).let { LinkEnd(it.profile, it.tracker.capabilities) }

    /** Where what was [said] of [one] to [other] can be written, the place of a click on "Confirm" first. */
    fun places(said: Said, one: ItemRef, other: ItemRef): List<LinkPlace> = linkPlaces(said, end(one), end(other))

    /** The places that the buttons of an [answer] that no tracker holds offer: once a tracker refused its native link, the other one first. */
    fun offered(answer: Answer): List<LinkPlace> = places(answer.said, answer.one, answer.other).let { if (answer.pair in refused) it.asReversed() else it.take(1) }

    /** Where the trackers hold each of the [answers], as the [cached] work items and the links kept say. */
    fun held(answers: List<Answer>, cached: Map<ItemRef, WorkItem>): Map<Answer, LinkPlace> {
        if (answers.isEmpty()) return emptyMap()
        val ties = store.nativeTies(profiles)
        return answers.mapNotNull { answer ->
            val (one, other) = answer.one to answer.other
            val place = when (answer.said) {
                Said.SAME_WORK, Said.RELATED -> LinkPlace.TRACKER.takeIf { Triple(one, LinkKind.RELATED, other) in ties }
                Said.BLOCKS -> if (Triple(one, LinkKind.BLOCKS, other) in ties) LinkPlace.TRACKER else LinkPlace.DESCRIPTION.takeIf { cached[other]?.let { declares(other, it, one) } == true }
                Said.MOVED, Said.REFUSED -> null
            }
            place?.let { answer to it }
        }.toMap()
    }

    private fun format(of: Reached): SectionFormat? =
        of.profile.dependencies?.takeIf { it.headings.isNotEmpty() }?.sectionFormat(of.profile.deliveryTracker.workItemLink, of.profile.requestLink, store.farReader(profiles, of.profile))

    /** Whether the section of [item], the work item [ref], names [blocker]. */
    private fun declares(ref: ItemRef, item: WorkItem, blocker: ItemRef): Boolean =
        format(of(ref))?.let { format -> declaredBlockers(item.description, format).elsewhere.any { it.ref == blocker } } == true

    /** The native links of [from] to [to], whose work item is [far], as its tracker has them now. */
    private suspend fun ties(from: ItemRef, to: ItemRef, far: WorkItem): Set<LinkType> =
        if (!(end(from) joins end(to))) emptySet()
        else of(from).tracker.links(from.number).filter { it.projectId == far.projectId && it.number == far.number }.map { it.type }.toSet()

    /**
     * Writes at that [place] what was [said] of [one] to [other], after reading both again: what stands already is not sent, and no other place
     * is taken. The caller lets one write through at a time.
     */
    suspend fun write(said: Said, one: ItemRef, other: ItemRef, place: LinkPlace?): LinkOutcome {
        val words = placeWords(place, one, other)
        if (place == null) return LinkOutcome(words)
        fun failed(why: String) = LinkOutcome(message("link.failed", words, why), failed = true)
        val blocks = said == Said.BLOCKS
        // The blocked one holds the link: the write goes to its own project (providers R42).
        val (from, to) = if (blocks) other to one else one to other
        val wanted = if (blocks) LinkType.IS_BLOCKED_BY else LinkType.RELATES_TO
        val of = of(from)
        val settings = of.profile.deliveryTracker
        return try {
            val item = of.tracker.workItem(from.number)
            val far = of(to).tracker.workItem(to.number)
            val ties = ties(from, to, far)
            fun remember() = store.saveItemLink(settings.apiUrl, settings.project, ItemLink(from.number, if (blocks) LinkKind.BLOCKED_BY else LinkKind.RELATED, far.webUrl, far.title, far.state))
            if (wanted in ties) {
                remember()
                return LinkOutcome(message("link.already", placeWords(LinkPlace.TRACKER, one, other)))
            }
            if (blocks && declares(from, item, to)) {
                store.saveWorkItem(settings.apiUrl, settings.project, item, of.tracking())
                return LinkOutcome(message("link.already", placeWords(LinkPlace.DESCRIPTION, one, other)))
            }
            if (blocks && (LinkType.BLOCKS in ties || declares(to, far, from))) return failed(message("link.mutual", "$from", "$to"))
            // A GitLab has one link between two work items; "relates to" is beside the others in a GitHub.
            if (place == LinkPlace.TRACKER && ties.any { it != LinkType.RELATES_TO || Capability.RELATED_LINKS in of.tracker.capabilities }) {
                refused += setOf(one, other)
                return failed(message("link.otherKind"))
            }
            val description = if (place == LinkPlace.TRACKER) null else {
                val known = of(to).profile.dependencies?.nearFinalStates.orEmpty()
                val blocker = FarItem(far.webUrl, far.title, blockerStatus(DependencyItem(far.number, far.state == WorkItemState.OPEN, far.labels), known), to)
                val markers = of.profile.dependencies!!.steeringMarkers
                withBlockerLine(item.description, blocker, format(of)!!, Markers(markers.start, markers.end)) ?: return failed(message("link.noLine", far.webUrl))
            }
            // A native link changes both work items, a line the blocked one alone.
            val changed = if (place == LinkPlace.TRACKER) listOf(of, of(to)) else listOf(of)
            if (changed.any { it.dryRun.holds(it.tracker) }) return LinkOutcome(message("link.held", words), held = true)
            if (description == null) {
                try {
                    of.tracker.linkTo(from.number, of(to).profile.deliveryTracker.project, to.number, blocks)
                } catch (e: TrackerException) {
                    // The answer may be lost and the link there.
                    val now = try { ties(from, to, far) } catch (_: TrackerException) { emptySet() }
                    if (wanted !in now) {
                        if (e.reason.refuses) refused += setOf(one, other)
                        throw e
                    }
                }
                remember()
            } else {
                store.saveWorkItem(settings.apiUrl, settings.project, of.tracker.update(from.number, WorkItemChange(description = description)), of.tracking())
            }
            refused -= setOf(one, other)
            LinkOutcome(words, sent = true)
        } catch (e: TrackerException) {
            failed(e.message.orEmpty())
        }
    }
}

/** Whether a tracker answered that it will not write the link, its licence or the rights of the token being too short: not a token refused, a limit of requests or no answer at all. */
private val TrackerError.refuses: Boolean
    get() = this is TrackerError.AccessDenied || this is TrackerError.ProjectNotFound || this is TrackerError.WorkItemNotFound || this is TrackerError.HttpStatus && status in 400..499
