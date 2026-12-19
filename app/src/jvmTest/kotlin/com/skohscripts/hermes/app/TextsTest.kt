package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.queues.AnomalyKind
import com.skohscripts.hermes.core.queues.Queue
import java.util.MissingResourceException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class TextsTest {
    /** work-queues R35: every pattern of the catalogue formats, every queue and inconsistency has its name, and a missing key throws. */
    @Test
    fun everyTextOfThePageIsInTheCatalogue() {
        for (key in messageKeys()) {
            assertTrue(message(key).isNotBlank(), key)
            assertTrue(message(key, 2, 3, 4, 5).isNotBlank(), key)
        }
        assertEquals(Queue.entries.map { "queue.${it.name}" }.toSet(), messageKeys().filter { it.startsWith("queue.") }.toSet() - "queue.count" - "queue.more")
        assertEquals(AnomalyKind.entries.map { "anomaly.${it.name}" }.toSet(), messageKeys().filter { it.startsWith("anomaly.") }.toSet())
        assertEquals("1 open work item", message("list.total", 1))
        assertEquals("12 open work items", message("list.total", 12))
        assertEquals("Queues not started and the waiting list are limited to 10 lines.", message("limit.limited", 10))
        assertEquals("The profile example has no `workQueues` object: the plan needs it.", message("toDo.profileLacks", "example", "workQueues"))
        assertFailsWith<MissingResourceException> { message("no.such.key") }
    }
}
