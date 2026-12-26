package com.skohscripts.hermes.core.links

import com.skohscripts.hermes.core.guards.Markers
import com.skohscripts.hermes.core.priorities.Stakeholder
import com.skohscripts.hermes.core.priorities.finalPriority
import com.skohscripts.hermes.core.profile.SteeringBlockSettings
import kotlin.math.round

/** A priority of the block or of the section (links R21, R27): a whole number, or one decimal; "-" for none. */
internal fun shown(value: Double?): String = when {
    value == null -> "-"
    value % 1.0 == 0.0 -> value.toLong().toString()
    else -> (round(value * 10) / 10).toString()
}

/** A time of the block or of the section (links R21, R27): the sixteen first characters of its text, the "T" as a space. */
internal fun shownTime(value: String?): String = value?.takeIf { it.isNotEmpty() }?.take(16)?.replace('T', ' ') ?: "-"

/** A text made safe for a table cell (links R21): one line, and no "|" that would end the cell. */
private fun cell(text: String?): String = text.orEmpty().replace(Regex("\\s*[\\r\\n]+\\s*"), " ").replace("|", "\\|").trim().ifEmpty { "-" }

/**
 * The steering block of a work item (links R21): what [links], the requests that target it, say, with the rating of
 * each of [stakeholders], between [markers], in the words of [texts]. [requestAddress] is the address of a request,
 * `{id}` being its number, and [syncedAt] the time of the sync.
 */
fun steeringBlock(
    links: List<RequestLink>,
    stakeholders: List<Stakeholder>,
    texts: SteeringBlockSettings,
    markers: Markers,
    requestAddress: String?,
    syncedAt: String,
): String {
    val lines = mutableListOf(markers.start, "### ${texts.title}", "")
    if (links.size > 1) {
        lines += "> " + texts.severalRequests.replace("{count}", "${links.size}").replace("{ids}", links.joinToString(", ") { "#${it.request}" })
        lines += ""
    }
    for (link in links) {
        if (links.size > 1) {
            lines += "#### " + texts.requestHeading.replace("{id}", "${link.request}")
            lines += ""
        }
        val request = requestAddress?.let { "[#${link.request}](${it.replace("{id}", "${link.request}")})" } ?: "#${link.request}"
        lines += listOf(
            "| ${texts.field} | ${texts.value} |",
            "| --- | --- |",
            "| ${texts.request} | $request |",
            "| ${texts.subject} | ${cell(link.subject)} |",
            "| ${texts.status} | ${cell(link.status)} |",
            "| ${texts.version} | ${cell(link.version)} |",
            "| ${texts.batch} | ${cell(link.batch)} |",
            "| **${texts.finalPriority}** | **${shown(finalPriority(link.arbitration, link.reviews, stakeholders))}** |",
            "| ${texts.modified} | ${shownTime(link.updatedAt)} |",
            "",
            "| ${texts.stakeholder} | ${texts.priority} | ${texts.comment} |",
            "| --- | --- | --- |",
        )
        for (stakeholder in stakeholders) {
            val review = link.reviews[stakeholder.id]
            lines += "| ${stakeholder.name} | ${shown(review?.priority?.toDouble())} | ${cell(review?.comment)} |"
        }
        lines += ""
    }
    lines += "_${texts.syncLine} ${shownTime(syncedAt)}_"
    lines += markers.end
    return lines.joinToString("\n")
}

/**
 * True when the opinions on [link] diverge (links R23): no arbitration, at least two of [stakeholders] rated, and
 * the highest rating minus the lowest reaches [threshold].
 */
fun opinionsDiverge(link: RequestLink, stakeholders: List<Stakeholder>, threshold: Int): Boolean {
    val ratings = stakeholders.mapNotNull { link.reviews[it.id]?.priority }
    return link.arbitration == null && ratings.size >= 2 && ratings.max() - ratings.min() >= threshold
}
