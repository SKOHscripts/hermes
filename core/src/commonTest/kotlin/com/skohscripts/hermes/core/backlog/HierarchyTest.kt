package com.skohscripts.hermes.core.backlog

import com.skohscripts.hermes.core.HierarchyItem
import com.skohscripts.hermes.core.HumanComment
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import kotlin.test.Test
import kotlin.test.assertEquals

class HierarchyTest {
    private fun items(vararg numbers: Long) = numbers.map { WorkItem(number = it, title = "Item $it", state = WorkItemState.OPEN, webUrl = "") }

    /** backlog R19: a parent is kept when the cache holds it, a node the cache does not hold is a task of its cached parent, and a comment becomes a day and one line. */
    @Test
    fun makesTheHierarchyOfTheCachedItems() {
        val nodes = listOf(
            HierarchyItem(1),
            HierarchyItem(2, parent = 1),
            // Its parent is not cached; itself as its parent.
            HierarchyItem(3, parent = 99),
            HierarchyItem(4, parent = 4),
            // Tasks: two of a cached item, in the order of their numbers; one of a task, one of nothing known.
            HierarchyItem(12, parent = 1, title = "Second task", state = WorkItemState.CLOSED, webUrl = "https://tracker.example.org/g/p/-/work_items/12"),
            HierarchyItem(11, parent = 1, title = "First task"),
            HierarchyItem(13, parent = 11, title = "Task of a task"),
            HierarchyItem(14, title = "Alone"),
        )
        val comments = mapOf(
            2L to HumanComment("Ana Example", "  Looks fine.\n\n  Ship it  \n", "2026-03-02T10:15:00Z"),
            3L to HumanComment("", "x".repeat(200)),
            11L to HumanComment("ben", "On a task"),
        )
        val hierarchy = projectHierarchy(setOf(1, 2, 3, 4), nodes, comments)
        assertEquals(mapOf(2L to 1L), hierarchy.parents)
        assertEquals(
            mapOf(1L to listOf(ChildTask(11, "First task", true), ChildTask(12, "Second task", false, "https://tracker.example.org/g/p/-/work_items/12"))),
            hierarchy.tasks,
        )
        assertEquals(mapOf(2L to LastComment("Ana Example", "2026-03-02", "Looks fine. Ship it"), 3L to LastComment("", "", "x".repeat(160))), hierarchy.lastComments)
        assertEquals(8, hierarchy.read)
        assertEquals(null, hierarchy.failure)
        assertEquals(null, hierarchy.commentsFailure)

        // Comments that could not be read leave the hierarchy as it is.
        val without = projectHierarchy(setOf(1, 2), nodes, null, "the query endpoint answered: no such field")
        assertEquals(mapOf(2L to 1L), without.parents)
        assertEquals(emptyMap(), without.lastComments)
        assertEquals("the query endpoint answered: no such field", without.commentsFailure)
        assertEquals(Hierarchy(), projectHierarchy(emptySet(), emptyList(), emptyMap()))
        assertEquals("a b c", excerpt("a\n b \r\n\n c"))
    }

    /** backlog R20: a child follows its parent when the parent is listed, children of children too, and an item keeps its place otherwise. */
    @Test
    fun ordersChildrenUnderTheirParent() {
        // The case of the reference: 2 under 5, 3 and 6 under 1, 4 whose parent is not listed.
        val order = inventoryOrder(items(1, 2, 3, 4, 5, 6), mapOf(2L to 5L, 3L to 1L, 4L to 99L, 6L to 1L))
        assertEquals(listOf(1L, 3L, 6L, 4L, 5L, 2L), order.items.map { it.number })
        assertEquals(mapOf(2L to 5L, 3L to 1L, 6L to 1L), order.children)
        assertEquals(mapOf(1L to 2, 5L to 1), order.childCounts)

        // A child of a child follows its own parent, where the reference drops it from the list.
        val deep = inventoryOrder(items(1, 2, 3, 4), mapOf(4L to 2L, 2L to 3L))
        assertEquals(listOf(1L, 3L, 2L, 4L), deep.items.map { it.number })
        assertEquals(mapOf(3L to 1, 2L to 1), deep.childCounts)

        // Parents that come back to the item: each keeps its place, and an item under one of them follows it.
        val loop = inventoryOrder(items(1, 2, 3, 4), mapOf(1L to 2L, 2L to 1L, 3L to 3L, 4L to 2L))
        assertEquals(listOf(1L, 2L, 4L, 3L), loop.items.map { it.number })
        assertEquals(mapOf(4L to 2L), loop.children)

        // A filtered list: the parent is not there, the child stays where it is and is no child here.
        val filtered = inventoryOrder(items(3, 6), mapOf(3L to 1L, 6L to 1L))
        assertEquals(listOf(3L, 6L), filtered.items.map { it.number })
        assertEquals(emptyMap(), filtered.children)
        assertEquals(InventoryOrder(emptyList(), emptyMap(), emptyMap()), inventoryOrder(emptyList(), mapOf(1L to 2L)))
    }
}
