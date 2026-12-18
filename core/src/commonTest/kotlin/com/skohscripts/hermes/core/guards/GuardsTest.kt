package com.skohscripts.hermes.core.guards

import com.skohscripts.hermes.core.guards.DescriptionProblem.Erased
import com.skohscripts.hermes.core.guards.DescriptionProblem.LostAttachments
import com.skohscripts.hermes.core.guards.DescriptionProblem.LostLines
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Invented tracker syntax, so that nothing here assumes a real tracker. */
class GuardsTest {
    private val steering = Markers("<!-- MANAGED:START -->", "<!-- MANAGED:END -->")

    // A file link, compared whole, and an inline image, compared by its first group, the file name.
    private val attachments = listOf(Regex("/files/[0-9]+/[^\\s)]+"), Regex("@img\\{(?:[a-z]+:)?([^}]+)\\}"))
    private val workItems = DescriptionRules(attachments, steering, blockedByHeading = "Waiting on")
    private val requests = DescriptionRules(attachments, steering)

    /** guards R1: emptying a non-empty description is refused alone; blank stays blank; no text counts as empty. */
    @Test
    fun refusesErasingADescription() {
        assertEquals(listOf(Erased), descriptionProblems("Goal\n/files/1/a.png\nTeam", " \n\t", workItems))
        assertEquals(listOf(Erased), descriptionProblems("Goal", null, requests))
        assertEquals(emptyList(), descriptionProblems("  ", "", workItems))
        assertEquals(emptyList(), descriptionProblems(null, "Goal", workItems))
    }

    /** guards R2: a lost reference is refused by file name, sorted; a reference kept anywhere, or added, passes. */
    @Test
    fun refusesLosingAnAttachmentReference() {
        // A reference compares whole: b.pdf of file 3 is lost even though b.pdf of file 1 stays.
        val old = "Goal /files/1/b.pdf\nSee /files/2/a.png and /files/3/b.pdf"
        assertEquals(
            listOf(LostAttachments(listOf("a.png", "b.pdf")), LostLines(listOf("See /files/2/a.png and /files/3/b.pdf"), 0)),
            descriptionProblems(old, "Goal /files/1/b.pdf\nSee a.png and b.pdf", workItems),
        )
        assertEquals(emptyList(), descriptionProblems("A /files/1/x.png", "New\nA /files/1/x.png\n/files/9/y.png", workItems))
        // An image compares by file name only: its style may change.
        assertEquals(emptyList(), descriptionProblems("@img{left:d.png}", "@img{left:d.png}\n@img{d.png}", requests))
        assertEquals(
            listOf(LostAttachments(listOf("d.png")), LostLines(listOf("@img{left:d.png}"), 0)),
            descriptionProblems("@img{left:d.png}", "d.png", requests),
        )
    }

    /** guards R3: team lines, compared trimmed, may move but not go; the steering block and the section are free. */
    @Test
    fun keepsEveryTeamLineOutsideManagedRegions() {
        val old = "Goal\n  Keep me  \n\n${steering.start}\n| old |\n${steering.end}\n\n## Waiting on\n\n- #4\n\n## Notes\n\nNote"
        assertEquals(emptyList(), descriptionProblems(old, "Note\nGoal\n## Notes\n## Waiting on\nKeep me", workItems))
        assertEquals(listOf(LostLines(listOf("Keep me", "## Notes"), 0)), descriptionProblems(old, "Goal\nNote", workItems))
        // Only the first section is managed; a second one is team text.
        assertEquals(
            listOf(LostLines(listOf("## Waiting on", "- #5"), 0)),
            descriptionProblems("## Waiting on\n- #4\n# Next\n## Waiting on\n- #5", "# Next", workItems),
        )
    }

    /** guards R3: the section heading takes any level from 1 to 6, any case, touching hashes and a colon. */
    @Test
    fun findsTheBlockedBySectionWithItsVariants() {
        assertEquals(7 until 31,blockedBySection("Intro\n\n### waiting  ON :\n\n#21\n\n# Next\n\n#22", "Waiting on"))
        assertEquals(0 until 16, blockedBySection("##Waiting on\n#1\n## Next", "Waiting on"))
        assertEquals(0 until 22, blockedBySection("#Waiting on\n#1\n#2 text", "Waiting on"))
        assertNull(blockedBySection("####### Waiting on\nWaiting on", "Waiting on"))
        assertNull(blockedBySection("## Waiting on it\n", "Waiting on"))
    }

    /** guards R4: a request has the same three rules, its steering section being its only managed region. */
    @Test
    fun appliesTheSameRulesToRequests() {
        val old = "Goal\n## Waiting on\n- #4\n${steering.start}\n| old |\n${steering.end}"
        assertEquals(listOf(Erased), descriptionProblems(old, "", requests))
        assertEquals(listOf(LostLines(listOf("## Waiting on", "- #4"), 0)), descriptionProblems(old, "Goal", requests))
        assertEquals(emptyList(), descriptionProblems(old, "- #4\n## Waiting on\nGoal", requests))
    }

    /** guards R5: attachments then lines; three lines shown, cut at 60 characters, duplicates kept, then the count. */
    @Test
    fun reportsEveryBrokenRuleInOneMessage() {
        val long = "x".repeat(70)
        val problems = descriptionProblems("/files/1/a.png\nSame\nSame\n$long\nFive\nSix", "Kept", workItems)
        assertEquals(
            listOf(LostAttachments(listOf("a.png")), LostLines(listOf("/files/1/a.png", "Same", "Same"), 3)),
            problems,
        )
        assertEquals(LostLines(listOf("x".repeat(60)), 0), descriptionProblems(long, "y", workItems).single())
        assertEquals(
            "The description is not written, as it would lose content: attachments would disappear: a.png; " +
                "team lines would disappear: \"/files/1/a.png\" / \"Same\" / \"Same\" (+3 more)",
            refusalMessage(problems),
        )
        assertEquals(
            "The description is not written, as it would lose content: the whole description would be erased",
            refusalMessage(listOf(Erased)),
        )
        assertEquals(
            "The description is not written, as it would lose content: team lines would disappear: \"Gone\"",
            refusalMessage(listOf(LostLines(listOf("Gone"), 0))),
        )
    }
}
