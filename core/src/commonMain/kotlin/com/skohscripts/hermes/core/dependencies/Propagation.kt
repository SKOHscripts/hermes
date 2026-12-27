package com.skohscripts.hermes.core.dependencies

import com.skohscripts.hermes.core.WorkItemChange

/** Why the engine changes a priority or a release (dependencies R10, R11), as the fixtures name it. */
enum class CauseKind { ONE_LEVEL_ABOVE_BLOCKED, DEFAULT_PRIORITY, BLOCKER_RELEASE, REQUEST_BLOCKER_VERSION, VERSION_PREFIX_ADDED }

/** A cause and the items it names: the items blocked, or the blocker whose release is taken. */
data class Cause(val kind: CauseKind, val items: List<Long> = emptyList())

/** One work item's new [priority] and new [release], `null` when unchanged, with their causes (dependencies R12). */
data class PlannedChange(val item: Long, val priority: Int?, val priorityCause: Cause?, val release: String?, val releaseCause: Cause?)

/** A blocker left at the top level with the item it blocks (dependencies R10). */
data class Tie(val blocked: Long, val blocker: Long)

/** The changes sorted by item, the items reported with the cycles and the ties, all sorted (dependencies R12). */
data class PropagationPlan(val changes: List<PlannedChange>, val cycles: List<Long>, val ties: List<Tie>)

/**
 * The releases and priorities to propagate along the dependencies of the [items] read (dependencies R9 to R12):
 * [requestVersions] by request number, [lowestPriority] the size of the priority scale, [releaseSuffix] the suffix of
 * the release convention. Nothing is lowered; a cycle member is never raised by what it blocks. With a scale of 0 level
 * no priority is planned, and with an empty suffix no release is (dependencies R47).
 */
fun propagationPlan(items: List<DependencyItem>, requestVersions: Map<Long, String>, lowestPriority: Int, releaseSuffix: String): PropagationPlan {
    val open = items.filter { it.open }
    val openIds = open.map { it.id }.toSet()
    // A dependency is (blocked, blocker), between two open items read (R9).
    val all = open.flatMap { item -> item.blockedBy.filter { it in openIds }.map { item.id to it } }
    val cycles = cycleMembers(all)
    // A cycle member blocks nothing here: never raised by the items it blocks, it gives them nothing either (R9).
    val edges = all.filterNot { it.second in cycles }

    val required = LinkedHashMap<Long, String>()
    for (item in open) {
        var best = ""
        for (request in item.requestBlockers) {
            val release = conventionRelease(requestVersions[request].orEmpty(), releaseSuffix)
            if (higher(release, best)) best = release
        }
        if (best.isNotEmpty()) required[item.id] = best
    }

    val releases = items.associate { it.id to it.release.orEmpty() }
    val priorities = items.associate { it.id to it.priority }
    val inDependency = edges.flatMap { it.toList() }.toSet()
    val startPriorities = priorities.mapValues { (id, level) -> level ?: lowestPriority.takeIf { it > 0 && id in inDependency } }
    // Only an open item's release is harmonised; a closed item keeps its own (R11).
    val start = releases.mapValues { (id, title) -> if (id in openIds) harmonised(title, releaseSuffix) else title }
    val newReleases = if (releaseSuffix.isEmpty()) releases else resolveReleases(start, edges, required)
    val newPriorities = resolvePriorities(startPriorities, edges)

    val raisedFor = LinkedHashMap<Long, MutableList<Long>>()
    for ((blocked, blocker) in edges) {
        val level = newPriorities[blocker] ?: continue
        if (level == startPriorities[blocker]) continue
        val blockedLevel = newPriorities[blocked] ?: continue
        if (level == oneLevelAbove(blockedLevel)) raisedFor.getOrPut(blocker) { mutableListOf() } += blocked
    }
    val ties = edges.filter { (blocked, blocker) -> newPriorities[blocked] == 1 && newPriorities[blocker] == 1 }
        .map { Tie(it.first, it.second) }.sortedWith(compareBy({ it.blocked }, { it.blocker }))
    val releaseCauses = releaseCauses(newReleases, releases, edges, required, releaseSuffix)

    val changes = releases.keys.sorted().mapNotNull { id ->
        val release = newReleases.getValue(id)
        val priority = newPriorities[id]
        val releaseChanged = release != releases[id]
        val priorityChanged = priority != priorities[id]
        if (!releaseChanged && !priorityChanged) return@mapNotNull null
        val priorityCause = when {
            !priorityChanged -> null
            raisedFor[id] != null -> Cause(CauseKind.ONE_LEVEL_ABOVE_BLOCKED, raisedFor.getValue(id).sorted())
            priorities[id] == null -> Cause(CauseKind.DEFAULT_PRIORITY)
            else -> null
        }
        PlannedChange(
            id,
            priority.takeIf { priorityChanged },
            priorityCause,
            release.takeIf { releaseChanged },
            releaseCauses[id].takeIf { releaseChanged },
        )
    }
    return PropagationPlan(changes, cycles.sorted(), ties)
}

/** The level of an item's first label that is a label of the [scale], highest level first, from 1 (dependencies R12). */
fun priorityLevel(labels: List<String>, scale: List<String>): Int? =
    labels.firstNotNullOfOrNull { label -> scale.indexOfFirst { it.equals(label, ignoreCase = true) }.takeIf { it >= 0 }?.plus(1) }

/**
 * The write of this change for an item at [currentPriority] (dependencies R12): the scale's label of the current level
 * removed and the new one added, the release set by its ID in [milestoneIds]; `null` when nothing is left to send.
 */
fun PlannedChange.toWorkItemChange(currentPriority: Int?, scale: List<String>, milestoneIds: Map<String, Long>): WorkItemChange? {
    val milestoneId = release?.let { milestoneIds[it] }
    val add = mutableListOf<String>()
    val remove = mutableListOf<String>()
    if (priority != null && priority != currentPriority) {
        if (currentPriority != null) remove += scale[currentPriority - 1]
        add += scale[priority - 1]
    }
    if (milestoneId == null && add.isEmpty()) return null
    return WorkItemChange(addLabels = add, removeLabels = remove, milestoneId = milestoneId)
}

private fun oneLevelAbove(level: Int) = maxOf(1, level - 1)

/** The items, or the themes (R34), on a cycle (R9): those that reach themselves through their blockers, one search per item. */
internal fun <T> cycleMembers(edges: List<Pair<T, T>>): Set<T> {
    val blockers = edges.groupBy({ it.first }, { it.second })
    return blockers.keys.filterTo(HashSet()) { start ->
        val seen = HashSet<T>()
        val next = ArrayDeque(blockers.getValue(start))
        var found = false
        while (next.isNotEmpty() && !found) {
            val item = next.removeLast()
            found = item == start
            if (seen.add(item)) next += blockers[item].orEmpty()
        }
        found
    }
}

/** Each blocked item takes a higher release of its blocker, each item a higher required release, until stable (R11). */
private fun resolveReleases(start: Map<Long, String>, edges: List<Pair<Long, Long>>, required: Map<Long, String>): Map<Long, String> {
    val releases = start.toMutableMap()
    repeat(start.size + 2) {
        var changed = false
        for ((blocked, blocker) in edges) {
            if (higher(releases.getValue(blocker), releases.getValue(blocked))) {
                releases[blocked] = releases.getValue(blocker)
                changed = true
            }
        }
        for ((id, release) in required) {
            if (higher(release, releases[id].orEmpty())) {
                releases[id] = release
                changed = true
            }
        }
        if (!changed) return releases
    }
    return releases
}

/** Each blocker is raised one level above the item it blocks, never lowered, until stable (R10). */
private fun resolvePriorities(start: Map<Long, Int?>, edges: List<Pair<Long, Long>>): Map<Long, Int?> {
    val levels = start.toMutableMap()
    repeat(start.size + 2) {
        var changed = false
        for ((blocked, blocker) in edges) {
            val wanted = oneLevelAbove(levels[blocked] ?: continue)
            val current = levels[blocker]
            if (current != null && current <= wanted) continue
            levels[blocker] = wanted
            changed = true
        }
        if (!changed) return levels
    }
    return levels
}

/** Why each changed release changed: a request blocker, else the first blocker with the same release, else the prefix. */
private fun releaseCauses(
    releases: Map<Long, String>,
    before: Map<Long, String>,
    edges: List<Pair<Long, Long>>,
    required: Map<Long, String>,
    suffix: String,
): Map<Long, Cause> {
    val causes = LinkedHashMap<Long, Cause>()
    for ((id, release) in required) {
        if (releases[id] != before[id] && release == releases[id]) causes[id] = Cause(CauseKind.REQUEST_BLOCKER_VERSION)
    }
    for ((blocked, blocker) in edges) {
        if (blocked in causes || releases[blocked] == before[blocked]) continue
        if (releases[blocker] == releases[blocked]) causes[blocked] = Cause(CauseKind.BLOCKER_RELEASE, listOf(blocker))
    }
    for ((id, title) in before) {
        if (id in causes || releases[id] == title) continue
        if (releases[id] == harmonised(title, suffix)) causes[id] = Cause(CauseKind.VERSION_PREFIX_ADDED)
    }
    return causes
}

/** A request's version as a release of the convention: trimmed, `v` prefixed, the suffix appended; empty, none (R11). */
private fun conventionRelease(version: String, suffix: String): String {
    val trimmed = version.trim()
    if (trimmed.isEmpty()) return ""
    return (if (trimmed[0].lowercaseChar() == 'v') trimmed else "v$trimmed") + suffix
}

/** A release of the convention written without its `v` prefix gets it; any other release stays as it is (R11). */
private fun harmonised(title: String, suffix: String): String {
    if (title.isEmpty() || !title.endsWith(suffix)) return title
    val version = title.dropLast(suffix.length)
    return if (version.isNotEmpty() && version[0].isDigit()) "v$title" else title
}

private val VERSION = Regex("v?(\\d+)(?:\\.(\\d+))?(?:\\.(\\d+))?")

/** True when release [a]'s version is higher than [b]'s: the first version found in each title, none the lowest (R11). */
internal fun higher(a: String, b: String): Boolean = RELEASE_ORDER.compare(a, b) > 0

/** Releases by their version, the lowest first (R11, R36). */
internal val RELEASE_ORDER: Comparator<String> = Comparator { a, b ->
    val x = versionKey(a)
    val y = versionKey(b)
    (0..2).firstOrNull { x[it] != y[it] }?.let { x[it].compareTo(y[it]) } ?: 0
}

private fun versionKey(title: String): List<Long> {
    val match = VERSION.find(title) ?: return listOf(-1, -1, -1)
    // shortcut: a number past a signed 64-bit integer compares as the largest one; no release is numbered that far.
    return (1..3).map { match.groupValues[it].ifEmpty { "0" }.toLongOrNull() ?: Long.MAX_VALUE }
}
