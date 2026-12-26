package com.skohscripts.hermes.core.links

import com.skohscripts.hermes.core.RequestTracker
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.guards.Markers
import com.skohscripts.hermes.core.guards.TimestampLines
import com.skohscripts.hermes.core.guards.isFinishedStatus
import com.skohscripts.hermes.core.guards.moveBlockToEnd
import com.skohscripts.hermes.core.guards.sameBlockContent
import com.skohscripts.hermes.core.guards.textileCellText
import com.skohscripts.hermes.core.priorities.Stakeholder
import com.skohscripts.hermes.core.priorities.finalPriority
import com.skohscripts.hermes.core.profile.SteeringSectionSettings

/** What a sync would write in the description of [request] (links R28): the [section], and the text [before] and [after]. */
data class PlannedSection(val request: Long, val section: String, val before: String, val after: String)

/** The markers around the section, as the guards take them. */
val SteeringSectionSettings.region: Markers get() = Markers(markers.start, markers.end)

/**
 * The steering section of the request of [link] (links R27), in the Textile markup of its tracker: its final priority and
 * the rating of each of [stakeholders], in the words of [settings], and never the work items; [syncedAt] is the time of
 * the sync.
 */
fun steeringSection(link: RequestLink, stakeholders: List<Stakeholder>, settings: SteeringSectionSettings, syncedAt: String): String = buildList {
    add(settings.markers.start)
    add("h3. ${settings.title}")
    add("")
    add("|_. ${settings.field} |_. ${settings.value} |")
    add("| *${settings.finalPriority}* | *${shown(finalPriority(link.arbitration, link.reviews, stakeholders))}* |")
    add("| ${settings.modified} | ${shownTime(link.updatedAt)} |")
    add("")
    add("|_. ${settings.stakeholder} |_. ${settings.priority} |_. ${settings.comment} |")
    for (stakeholder in stakeholders) {
        val review = link.reviews[stakeholder.id]
        add("| ${textileCellText(stakeholder.name)} | ${shown(review?.priority?.toDouble())} | ${textileCellText(review?.comment)} |")
    }
    add("")
    add("_${settings.syncLine} ${shownTime(syncedAt)}_")
    add(settings.markers.end)
}.joinToString("\n")

/** [description] with [section] as its last lines, or `null` when the one it holds says the same thing, its times aside (links R28). */
private fun withSection(description: String, section: String, settings: SteeringSectionSettings): String? {
    val held = settings.region.region.find(description)?.value
    // Redmine tells the watchers of each change: a section that says nothing new is never written again.
    if (held != null && sameBlockContent(held, section, TimestampLines("_" + settings.syncLine, settings.modified))) return null
    return moveBlockToEnd(description, section, settings.region)
}

/**
 * The sections to write after the sync [read] (links R28), in the order of its links: one for each request read by it,
 * with a work item or not, that is not finished and whose section would say something new. [now] is the time of the sync.
 */
fun plannedSections(read: SyncResult, stakeholders: List<Stakeholder>, settings: SteeringSectionSettings, now: String): List<PlannedSection> = read.links.mapNotNull { link ->
    val before = read.descriptions[link.request]
    if (before == null || isFinishedStatus(link.status, settings.finishedStatuses)) return@mapNotNull null
    val section = steeringSection(link, stakeholders, settings, now)
    withSection(before, section, settings)?.let { PlannedSection(link.request, section, before, it) }
}

/**
 * Sends the [planned] sections to [tracker], each put in the description its request has now, not in the one the plan
 * read (links R29); answers the requests written. A failure is told to [failed] and does not stop the others.
 */
suspend fun sendSections(planned: List<PlannedSection>, tracker: RequestTracker, settings: SteeringSectionSettings, failed: (request: Long, why: String) -> Unit): List<Long> =
    planned.filter {
        try {
            tracker.updateDescription(it.request) { live -> withSection(live, it.section, settings) }
        } catch (e: TrackerException) {
            failed(it.request, e.message.orEmpty())
            false
        }
    }.map { it.request }
