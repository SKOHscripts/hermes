package com.skohscripts.hermes.core.guards

import com.skohscripts.hermes.core.guards.DescriptionProblem.Erased
import com.skohscripts.hermes.core.guards.DescriptionProblem.LostAttachments
import com.skohscripts.hermes.core.guards.DescriptionProblem.LostLines
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Invented tracker syntax, so that nothing here assumes a real tracker. */
class GuardsTest {
    private val steering = Markers("<!-- MANAGED:START -->", "<!-- MANAGED:END -->")

    // A file link, compared whole, and an inline image, compared by its first group, the file name.
    private val attachments = listOf(Regex("/files/[0-9]+/[^\\s)]+"), Regex("@img\\{(?:[a-z]+:)?([^}]+)\\}"))
    private val workItems = DescriptionRules(attachments, steering, blockedByHeadings = listOf("Waiting on", "Dépend de"))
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

    /**
     * guards R3: the section heading takes any level from 1 to 6, any case, touching hashes and a colon, and any of the
     * accepted spellings; no spelling, no section.
     */
    @Test
    fun findsTheBlockedBySectionWithItsVariants() {
        val headings = listOf("Waiting on", "Dépend de")
        assertEquals(7 until 31, blockedBySection("Intro\n\n### waiting  ON :\n\n#21\n\n# Next\n\n#22", headings))
        assertEquals(0 until 16, blockedBySection("##Waiting on\n#1\n## Next", headings))
        assertEquals(0 until 22, blockedBySection("#Waiting on\n#1\n#2 text", headings))
        assertNull(blockedBySection("####### Waiting on\nWaiting on", headings))
        assertNull(blockedBySection("## Waiting on it\n", headings))
        // The second spelling, upper case and accented: case is ignored beyond ASCII on both targets.
        assertEquals(6 until 24, blockedBySection("Intro\n## DÉPEND DE\n- #3\n## Next", headings))
        assertNull(blockedBySection("## Depend de\n- #3", headings))
        assertNull(blockedBySection("## Waiting on\n- #3", emptyList()))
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

    /** guards R6: line endings, timestamp lines and blank edges do not count; any other change does. */
    @Test
    fun ignoresTimestampsAndLineEndings() {
        val timestamps = TimestampLines("_Synced on:", "Changed at")
        val a = "START\n| Rank | 2 |\n| Changed at | 2026-03-17 |\n_Synced on: 2026-03-18_\nEND"
        val b = "\r\nSTART\r\n| Rank | 2 |\r|  Changed at  | 2026-03-18 |\r\n_Synced on: 2026-03-19_\r\nEND\n\n"
        assertTrue(sameBlockContent(a, b, timestamps))
        assertFalse(sameBlockContent(a, a.replace("| 2 |", "| 1 |"), timestamps))
        // Only whole timestamp lines are ignored, not the label elsewhere.
        assertFalse(sameBlockContent(a, a.replace("| Rank |", "| Rank Changed at |"), timestamps))
        assertTrue(sameBlockContent(null, "\n", timestamps))
    }

    /** guards R7: an existing steering block is replaced where it is; otherwise the block is appended. */
    @Test
    fun replacesOrAppendsTheSteeringBlock() {
        val block = "${steering.start}\nnew \$1 \\n\n${steering.end}"
        assertEquals(
            "Goal\n\n$block\n\nNotes",
            replaceOrAppendBlock("Goal\n\n${steering.start}\nold\n${steering.end}\n\nNotes", block, steering),
        )
        assertEquals("Goal\n\n$block\n", replaceOrAppendBlock("Goal \n\n", block, steering))
        assertEquals("$block\n", replaceOrAppendBlock(null, block, steering))
        assertEquals("$block\n", replaceOrAppendBlock(" \n", block, steering))
    }

    /** guards R8: the request section is removed wherever it is and appended as the last lines. */
    @Test
    fun movesTheRequestSectionToTheEnd() {
        val block = "${steering.start}\nnew\n${steering.end}"
        assertEquals(
            "Goal\n\n\n\nLater\n\n$block\n",
            moveBlockToEnd("Goal\n\n${steering.start}\nold\n${steering.end}\n\nLater", block, steering),
        )
        assertEquals("Goal\n\n$block\n", moveBlockToEnd("Goal", block, steering))
        assertEquals("$block\n", moveBlockToEnd("${steering.start}\nold\n${steering.end}\n", block, steering))
        assertEquals("$block\n", moveBlockToEnd(null, block, steering))
    }

    /** guards R9: cell text is flattened, its separator escaped and its markup wrapped; nothing is a dash. */
    @Test
    fun makesCellTextInert() {
        assertEquals("==a b c==", textileCellText(" a\n\tb\u00a0 c\r\n"))
        assertEquals("==x &#124; *y*==", textileCellText("x | *y*"))
        assertEquals("-", textileCellText("\n "))
        assertEquals("-", textileCellText(null))
    }

    /** guards R12: an "=" of the text is escaped, so "==" inside it cannot end the inert wrapper early. */
    @Test
    fun escapesEqualsSignsInCells() {
        assertEquals("==a &#61;&#61; *b* &#61;&#61; c==", textileCellText("a == *b* == c"))
        assertEquals("==x&#61;==", textileCellText("x="))
    }

    /** guards R10: a status is finished when it starts with a finished one, case and accents ignored on both sides. */
    @Test
    fun recognisesFinishedStatuses() {
        val finished = listOf("Done", " Résumé sent ")
        assertTrue(isFinishedStatus("DONE: shipped", finished))
        assertTrue(isFinishedStatus("resume sent", finished))
        assertTrue(isFinishedStatus("Re\u0301sume\u0301 sent twice", finished)) // already decomposed accents
        assertTrue(isFinishedStatus("RÉSUMÉ SENT", listOf("resume")))
        assertFalse(isFinishedStatus("Not done", finished))
        assertFalse(isFinishedStatus("", finished))
        assertFalse(isFinishedStatus(null, finished))
        assertFalse(isFinishedStatus("Done", emptyList()))
    }

    /** guards R11: reads and read-only paths pass; a write needs one required capability, unless there is no role. */
    @Test
    fun locksWritesTheRoleLacks() {
        val required = setOf("items.write", "admin")
        val readOnly = listOf("/query")
        assertTrue(writeAllowed("head", "/items/1", required, emptySet(), readOnly))
        assertTrue(writeAllowed("POST", "/v1/query", required, emptySet(), readOnly))
        assertFalse(writeAllowed("POST", "/query/run", required, emptySet(), readOnly))
        assertFalse(writeAllowed("PATCH", "/items/1", required, setOf("links.write"), readOnly))
        assertTrue(writeAllowed("PATCH", "/items/1", required, setOf("admin"), readOnly))
        assertTrue(writeAllowed("DELETE", "/items/1", required, null, readOnly))
        assertFalse(writeAllowed("DELETE", "/items/1", emptySet(), emptySet(), readOnly))
    }
}
