package com.skohscripts.hermes.core.links

import com.skohscripts.hermes.core.priorities.Review
import com.skohscripts.hermes.core.priorities.Stakeholder
import com.skohscripts.hermes.core.profile.MarkerSettings
import com.skohscripts.hermes.core.profile.SteeringSectionSettings
import kotlin.test.Test
import kotlin.test.assertEquals

/** The steering section of a request, in the Textile markup of its tracker. */
class SteeringSectionTest {
    private val people = listOf(Stakeholder("amy", "Amy Lind", owner = true), Stakeholder("bo", "Bo Chen"), Stakeholder("cy", "Cy | Ops"))
    private val settings = SteeringSectionSettings(MarkerSettings("<!-- S:START -->", "<!-- S:END -->"), listOf("Closed", "Rejeté"))
    private val link = RequestLink(
        101, listOf(12), status = "New", updatedAt = "2026-03-02T10:15:30Z", syncedAt = "T1",
        reviews = mapOf("amy" to Review(1, "Before\r\n*June*"), "bo" to Review(2, "a = b | c")),
    )
    private val section = steeringSection(link, people, settings, "2026-03-18 09:00")

    private fun planned(link: RequestLink, description: String?, now: String = "2026-03-19 09:00") = plannedSections(
        SyncResult(listOf(link), 1, 0, 0, if (description == null) emptyMap() else mapOf(link.request to description)), people, settings, now,
    )

    /** links R27: the title, the final priority, the time of the last change, one row for each stakeholder with a dash for what is missing, and the time of the sync, in the order and the markup of the reference; no work item is named. */
    @Test
    fun writesTheSectionInTextile() {
        assertEquals(
            """
            <!-- S:START -->
            h3. Priorities (synchronised - do not edit by hand)

            |_. Field |_. Value |
            | *Final priority* | *1.5* |
            | Modified in the request tracker | 2026-03-02 10:15 |

            |_. Stakeholder |_. Priority |_. Comment |
            | ==Amy Lind== | 1 | ==Before *June*== |
            | ==Bo Chen== | 2 | ==a &#61; b &#124; c== |
            | ==Cy &#124; Ops== | - | - |

            _Last synchronised: 2026-03-18 09:00_
            <!-- S:END -->
            """.trimIndent(),
            section,
        )
        val bare = steeringSection(RequestLink(7), emptyList(), settings.copy(finalPriority = "Priorité finale", syncLine = "Dernière synchro :"), "2026-03-18 09:00")
        assertEquals(listOf("| *Priorité finale* | *-* |", "| Modified in the request tracker | - |", "_Dernière synchro : 2026-03-18 09:00_"), bare.lines().filter { "Priorité" in it || "Modified" in it || "synchro :" in it })
    }

    /** links R28: the section goes to the end, wherever it was, and is left when only its times differ, the line endings of the tracker aside; a finished request and one that was not read are left, and one without work item is not. */
    @Test
    fun plansOnlyWhatSaysSomethingNew() {
        assertEquals(listOf("Goal\n\n$section\n"), planned(link, "Goal", "2026-03-18 09:00").map { it.after })
        val later = link.copy(updatedAt = "2026-03-18T09:00:01Z")
        assertEquals(emptyList(), planned(later, "Goal\n\n$section\n"))
        assertEquals(emptyList(), planned(later, "Goal\n\n$section\n".replace("\n", "\r\n")))

        val rated = later.copy(arbitration = 0, workItems = emptyList())
        val moved = planned(rated, "Goal\n\n$section\n\nTyped below").single()
        assertEquals("Goal\n\n\n\nTyped below\n\n${steeringSection(rated, people, settings, "2026-03-19 09:00")}\n", moved.after)
        assertEquals(101L to "Goal\n\n$section\n\nTyped below", moved.request to moved.before)

        assertEquals(emptyList(), planned(rated.copy(status = "closed (done)"), "Goal"))
        assertEquals(emptyList(), planned(rated.copy(status = "REJETE"), "Goal"))
        assertEquals(emptyList(), planned(rated, null))
    }
}
