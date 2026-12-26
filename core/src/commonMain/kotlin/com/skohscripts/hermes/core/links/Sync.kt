package com.skohscripts.hermes.core.links

import com.skohscripts.hermes.core.Request
import com.skohscripts.hermes.core.RequestCapability
import com.skohscripts.hermes.core.RequestTracker
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.guards.fold

/** What a sync did (links R8): the links after it, its counts, and the description of each request it read, which no link keeps. */
data class SyncResult(val links: List<RequestLink>, val read: Int, val failed: Int, val discovered: Int, val descriptions: Map<Long, String> = emptyMap())

/**
 * This link with what [request] says (links R8): its data, the values of [followedFields], found by name without case
 * or accents, and the values before. [now] becomes the time of the last sync when the data changed, the followed
 * fields apart, or at the first sync.
 */
fun RequestLink.withRequest(request: Request, followedFields: List<String>, now: String): RequestLink {
    val read = copy(
        subject = request.subject,
        status = request.status,
        batch = request.batch,
        version = request.targetVersion,
        closedAt = request.closedAt,
        updatedAt = request.updatedAt,
    )
    val byName = request.customFields.entries.associate { fold(it.key) to it.value }
    return read.copy(
        followed = followedFields.associateWith { byName[fold(it)].orEmpty() },
        followedBefore = followed,
        error = null,
        syncedAt = if (read != this || syncedAt == null) now else syncedAt,
    )
}

/**
 * The links to add for the leaves of [roots] in [tracker] (links R9): a root that was not itself discovered and has
 * work items gives its leaves that have no link in [links], with its work items. A failed read is told to [failed]
 * and skipped.
 */
suspend fun discoverSubRequests(links: List<RequestLink>, roots: List<RequestLink>, tracker: RequestTracker, failed: (String) -> Unit): List<RequestLink> {
    if (RequestCapability.SUB_REQUESTS !in tracker.capabilities) return emptyList()
    val known = links.map { it.request }.toMutableSet()
    val found = mutableListOf<RequestLink>()
    for (root in roots.filter { it.parent == null && it.workItems.isNotEmpty() }) {
        val leaves = try {
            tracker.leafSubRequests(root.request)
        } catch (e: TrackerException) {
            failed("sub-requests of #${root.request}: ${e.message}")
            continue
        }
        // `add` is false for a request that has a link, the root itself included.
        for (leaf in leaves) if (known.add(leaf)) found += RequestLink(leaf, root.workItems, parent = root.request)
    }
    return found
}

/**
 * The sync of [links] (links R8, R9), or of the link of the request [only] among them (links R20): the discovery,
 * then the read of every request, the new links included; a read that fails keeps its error on its link, is told
 * to [failed], and does not stop the others.
 */
suspend fun syncLinks(
    links: List<RequestLink>,
    tracker: RequestTracker,
    followedFields: List<String>,
    now: String,
    failed: (String) -> Unit,
    only: Long? = null,
): SyncResult {
    val discovered = discoverSubRequests(links, links.filter { only == null || it.request == only }, tracker, failed)
    var failures = 0
    var read = 0
    val descriptions = mutableMapOf<Long, String>()
    val synced = (links + discovered).map { link ->
        if (only != null && link.request != only && link !in discovered) return@map link
        read++
        try {
            val request = tracker.request(link.request)
            descriptions[link.request] = request.description
            link.withRequest(request, followedFields, now)
        } catch (e: TrackerException) {
            failures++
            failed("#${link.request}: ${e.message}")
            link.copy(error = e.message)
        }
    }
    return SyncResult(synced, read - failures, failures, discovered.size, descriptions)
}
