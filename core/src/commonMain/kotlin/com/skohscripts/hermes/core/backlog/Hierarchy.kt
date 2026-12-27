package com.skohscripts.hermes.core.backlog

import com.skohscripts.hermes.core.HierarchyItem
import com.skohscripts.hermes.core.HumanComment
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import kotlinx.serialization.Serializable

/** A child of a cached work item that the cache does not hold, a task (backlog R19). */
@Serializable
data class ChildTask(val number: Long, val title: String, val open: Boolean, val webUrl: String = "")

/** The last comment a person wrote on a work item (backlog R19): [day] is `YYYY-MM-DD` or empty, [excerpt] one line of 160 characters at most. */
@Serializable
data class LastComment(val author: String, val day: String, val excerpt: String)

/**
 * What a refresh read of the hierarchy of a project (backlog R19): the parent of each cached item that has a cached
 * one, the tasks of each cached item, the last comment of each cached item that has one, and how the read went.
 * [failure] is what stopped the read of the hierarchy, in which case nothing else is known; [commentsFailure] what
 * stopped the read of the comments alone.
 */
@Serializable
data class Hierarchy(
    val parents: Map<Long, Long> = emptyMap(),
    val tasks: Map<Long, List<ChildTask>> = emptyMap(),
    val lastComments: Map<Long, LastComment> = emptyMap(),
    val read: Int = 0,
    val failure: String? = null,
    val commentsFailure: String? = null,
)

/**
 * Makes the hierarchy of the cached items (backlog R19) from what the tracker answered: [nodes], every work item of
 * the project with its parent, and [comments], the last comment of each, `null` when they could not be read. A parent
 * is kept when the cache holds it and it is not the item itself; a node that the cache does not hold is a task of its
 * cached parent, and is left out otherwise.
 */
fun projectHierarchy(cached: Set<Long>, nodes: List<HierarchyItem>, comments: Map<Long, HumanComment>?, commentsFailure: String? = null): Hierarchy {
    val parents = nodes.filter { it.number in cached && it.parent != null && it.parent in cached && it.parent != it.number }.associate { it.number to it.parent!! }
    val tasks = nodes.filter { it.number !in cached && it.parent in cached }
        .groupBy({ it.parent!! }) { ChildTask(it.number, it.title, it.state == WorkItemState.OPEN, it.webUrl) }
        .mapValues { (_, children) -> children.sortedBy { it.number } }
    val last = comments.orEmpty().filterKeys { it in cached }.mapValues { (_, comment) -> LastComment(comment.author, comment.createdAt.take(10), excerpt(comment.body)) }
    return Hierarchy(parents, tasks, last, nodes.size, commentsFailure = commentsFailure)
}

/** A comment as one line of 160 characters at most (backlog R19). */
fun excerpt(body: String): String = body.trim().replace(Regex("\\s*\\n\\s*"), " ").take(160)

/** The inventory in its order (backlog R20): [children] gives each listed child its parent, [childCounts] each parent its number of listed children. */
data class InventoryOrder<T, K>(val items: List<T>, val children: Map<K, K>, val childCounts: Map<K, Int>)

/** The [items] of one tracker in the order of the inventory (backlog R20), their [parents] by number. */
fun inventoryOrder(items: List<WorkItem>, parents: Map<Long, Long>): InventoryOrder<WorkItem, Long> = inventoryOrder(items, parents, WorkItem::number)

/**
 * Orders [items], each with its [key], for the inventory (backlog R20): an item whose parent is in the list follows it, after the parent's
 * earlier children and their own, each group in the order of the list; any other item keeps its place. An item whose
 * chain of parents comes back to itself keeps its place too.
 */
fun <T, K> inventoryOrder(items: List<T>, parents: Map<K, K>, key: (T) -> K): InventoryOrder<T, K> {
    val listed = items.map(key).toSet()
    // Whether the parents of the item lead back to it; a chain that reaches a loop of other items stops there.
    fun inLoop(number: K): Boolean {
        val seen = mutableSetOf<K>()
        var current = parents[number]
        while (current != null && current in listed && seen.add(current)) {
            if (current == number) return true
            current = parents[current]
        }
        return false
    }
    val parentOf = items.map(key).mapNotNull { child -> parents[child]?.takeIf { it in listed && !inLoop(child) }?.let { child to it } }.toMap()
    val childrenOf = items.filter { key(it) in parentOf }.groupBy { parentOf.getValue(key(it)) }
    val ordered = mutableListOf<T>()
    fun place(item: T) {
        ordered += item
        childrenOf[key(item)].orEmpty().forEach(::place)
    }
    items.filter { key(it) !in parentOf }.forEach(::place)
    return InventoryOrder(ordered, parentOf, childrenOf.mapValues { it.value.size })
}
