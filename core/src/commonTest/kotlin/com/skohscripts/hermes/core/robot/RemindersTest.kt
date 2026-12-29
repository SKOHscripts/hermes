package com.skohscripts.hermes.core.robot

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.categorisation.Criterion
import com.skohscripts.hermes.core.dependencies.SectionFormat
import com.skohscripts.hermes.core.guards.Markers
import com.skohscripts.hermes.core.profile.ReminderSettings
import com.skohscripts.hermes.core.profile.ThemeSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Instant

/** Invented items, labels and people: nothing here assumes a real tracker. */
class RemindersTest {
    private val criteria = listOf(Criterion("Priority", "priority::"), Criterion("Theme", "theme:"))
    private val themes = ThemeSettings("theme:", ":")
    private val settings = ReminderSettings("to-sort", "2026-03-01")
    private val now = Instant.parse("2026-03-18T07:00:00Z")
    private val section = SectionFormat(
        headings = listOf("Waiting on"),
        columns = listOf("Blocker", "Origin", "Version", "State", "Blocking"),
        workItemSource = "Board",
        requestSource = "Desk",
        liftedWords = listOf("cleared"),
        blockingWord = "**blocking**",
        openWord = "open",
        developmentFinishedWord = "built",
        closedWord = "done",
        help = "_Add a work item number here._",
        table = Markers("<!-- WAIT:START -->", "<!-- WAIT:END -->"),
        syncMarker = "<!-- WAIT:LINKS {ids} -->",
        contextMarkers = Markers("<!-- WAIT:CONTEXT {id} -->", "<!-- WAIT:CONTEXT:END -->"),
        workItemLink = Regex("/board/items/(\\d+)"),
        requestLink = Regex("/desk/(\\d+)"),
        workItemUrl = null,
        requestUrl = null,
    )

    private fun item(
        number: Long,
        created: String?,
        vararg labels: String,
        updated: String? = created,
        open: Boolean = true,
        author: String? = "ana",
        assignees: List<String> = emptyList(),
        description: String = "",
    ) = WorkItem(
        number, "Item $number", if (open) WorkItemState.OPEN else WorkItemState.CLOSED, "", description, labels.toList(),
        assignees = assignees, author = author, createdAt = created, updatedAt = updated,
    )

    private fun reminder(number: Long, created: String, followUp: Int? = null) =
        Reminder(item(number, created), listOf(Missing("Priority", "priority::", MissingRule.ONE)), followUp)

    /** ci-robot R9: the criteria without value in the profile's order, then one entry per theme to specify, which does not make the theme criterion missing. */
    @Test
    fun listsWhatAnItemMisses() {
        val known = setOf("theme:billing", "theme:billing:invoices", "theme:search", "priority::low", "team::a")
        assertEquals(
            listOf(Missing("Priority", "priority::", MissingRule.ONE), Missing("Theme", "theme:", MissingRule.SEVERAL)),
            missingCriteria(listOf("team::a", "priority:low"), known, criteria, themes),
        )
        assertEquals(
            listOf(Missing("Precise theme", "theme:billing:", MissingRule.SUB_THEME)),
            missingCriteria(listOf("priority::low", "theme:billing", "theme:search"), known, criteria, themes),
        )
        // The rule of the precise themes is off: the theme is enough.
        assertEquals(emptyList(), missingCriteria(listOf("priority::low", "theme:billing"), known, criteria, null))
        assertEquals(emptyList(), missingCriteria(listOf("priority::low", "theme:billing:invoices"), known, criteria, themes))
        assertEquals(listOf("only one", "at least one", "choose a sub-theme of"), MissingRule.entries.map { it.text })
    }

    /** ci-robot R10: first reminders after the delay to the second, new items first then older ones newest first; follow-ups by whole days, longest waiting first; lifts; closed items left alone. */
    @Test
    fun plansRemindersFollowUpsAndLifts() {
        val items = listOf(
            item(1, "2026-03-15T09:00:00Z"),
            item(2, "2026-03-16T07:00:00Z"), // exactly the delay
            item(3, "2026-03-16T07:00:01Z"), // one second short
            item(4, "2026-03-05T09:00:00.000+02:00"),
            item(5, "2026-02-10T09:00:00Z"),
            item(6, "2025-12-01T09:00:00Z"),
            item(7, "2026-03-02T09:00:00Z", "priority::low", "theme:search"),
            item(8, "2026-03-02T09:00:00Z", open = false),
            item(9, "2026-02-02T09:00:00Z", "to-sort", "priority::low", "theme:search"),
            item(10, "2026-02-02T09:00:00Z", "to-sort", updated = "2026-03-11T23:59:59Z"),
            item(11, "2026-02-02T09:00:00Z", "to-sort", updated = "2026-03-12T00:00:00Z"),
            item(12, "2026-02-02T09:00:00Z", "to-sort", "to-sort-no-answer", updated = "2026-03-01T09:00:00Z"),
            item(13, "2026-02-02T09:00:00Z", "to-sort", updated = "2026-02-20T09:00:00Z"),
            item(14, null),
            item(15, "2026-02-02T09:00:00Z", "to-sort", updated = null),
            item(16, "2026-02-02T09:00:00Z", "to-sort", "priority::low", "theme:search", open = false),
        )
        val plan = reminderPlan(items, criteria, themes, settings, now)
        assertEquals(listOf(4L, 1L, 2L, 5L, 6L), plan.reminders.map { it.item.number })
        assertEquals(listOf(13L, 10L), plan.followUps.map { it.item.number })
        assertEquals(listOf(9L), plan.lifts.map { it.number })
        assertEquals(listOf("Priority", "Theme"), plan.reminders.first().missing.map { it.name })
        assertEquals(listOf<Int?>(null, null), plan.followUps.map { it.followUp })

        fun followUps(with: ReminderSettings) = reminderPlan(items, criteria, themes, with, now).followUps.size
        assertEquals(0, followUps(settings.copy(followUpDays = 0)))
        assertEquals(0, followUps(settings.copy(maxFollowUps = 0)))
        // The "no answer" label is the profile's: with another one, item 12 no longer carries it.
        assertEquals(3, followUps(settings.copy(noAnswerLabel = "silent")))
        assertEquals(listOf(4L, 1L, 2L, 3L, 5L, 6L), reminderPlan(items, criteria, themes, settings.copy(delayDays = 0), now).reminders.map { it.item.number })
    }

    /** ci-robot R11: the author of a new item, the assignees of an older one, its author without assignee, nobody without either. */
    @Test
    fun namesTheRecipients() {
        assertEquals(listOf("ana"), reminderRecipients(item(1, "2026-03-01T00:00:00Z", assignees = listOf("ben")), "2026-03-01"))
        assertEquals(listOf("ben", "cleo"), reminderRecipients(item(2, "2026-02-28T23:59:59Z", assignees = listOf("ben", "cleo")), "2026-03-01"))
        assertEquals(listOf("ana"), reminderRecipients(item(3, "2025-11-02T09:00:00Z"), "2026-03-01"))
        assertEquals(emptyList(), reminderRecipients(item(4, "2026-03-10T09:00:00Z", author = null), "2026-03-01"))
        // No creation date: an older item.
        assertEquals(listOf("ben"), reminderRecipients(item(5, null, assignees = listOf("ben")), "2026-03-01"))
    }

    /** ci-robot R12: the leaf themes of the blockers of the section and of the linked items, that the item neither carries nor specifies, sorted, eight at most, with their items. */
    @Test
    fun suggestsTheThemesOfRelatedItems() {
        val reminded = item(1, "2026-03-10T09:00:00Z", "theme:search", "theme:reports:weekly", description = "Goal\n\n## Waiting on\n\n- #2\n- #9\n")
        val others = listOf(
            reminded,
            item(2, null, "theme:billing", "theme:billing:invoices", "kind::bug"),
            item(3, null, "theme:billing:invoices", "theme:reports", "theme:search"),
            item(4, null, "theme:search:ranking"),
            item(5, null, "theme:unrelated"),
        ).associateBy { it.number }
        assertEquals(
            listOf(Suggestion("theme:billing:invoices", listOf(2, 3)), Suggestion("theme:search:ranking", listOf(4))),
            suggestedThemes(reminded, others, listOf(4, 3, 1, 3, 77), themes, section),
        )
        val many = (10L..19L).associateWith { item(it, null, "theme:t${19 - it}") }
        val suggested = suggestedThemes(item(1, null), many, many.keys, themes, section)
        assertEquals((0..7).map { "theme:t$it" }, suggested.map { it.theme })
        assertEquals(emptyList(), suggestedThemes(reminded, others, emptyList(), ThemeSettings("area:", ":"), section))
    }

    /** ci-robot R13: the first reminder, a numbered follow-up and the last one, with their mentions, what is missing, the suggestions and the hidden marker. */
    @Test
    fun writesTheReminderText() {
        val missing = listOf(
            Missing("Priority", "priority::", MissingRule.ONE),
            Missing("Theme", "theme:", MissingRule.SEVERAL),
            Missing("Precise theme", "theme:billing:", MissingRule.SUB_THEME),
        )
        val first = Reminder(item(1, "2026-03-10T09:00:00Z"), missing)
        assertEquals(
            """
            @ana @ben Please complete the categorisation of this work item. It misses:

            - **Priority**: only one `priority::…`
            - **Theme**: at least one `theme:…`
            - **Precise theme**: choose a sub-theme of `theme:billing:…`

            Themes of the linked or blocking work items, to add if they also concern this one:

            - ~"theme:search:ranking" (#3, #4)
            - ~"theme:shop" (#7)

            Please also check that **every** theme concerned is present, at the most precise level.

            The label ~"to-sort" is removed automatically once the work item is complete.

            <!-- categorisation-reminder -->
            """.trimIndent(),
            reminderText(first, listOf("ana", "ben"), listOf(Suggestion("theme:search:ranking", listOf(3, 4)), Suggestion("theme:shop", listOf(7))), settings),
        )
        // A listed criterion names each of its labels.
        val listed = reminderText(Reminder(first.item, listOf(Missing("Type", "bug, enhancement", MissingRule.SEVERAL)), 0), emptyList(), emptyList(), settings)
        assertTrue("- **Type**: at least one `bug`, `enhancement`" in listed.lines(), listed)
        val short = listOf(Missing("Priority", "priority::", MissingRule.ONE))
        fun text(followUp: Int?, with: ReminderSettings = settings) = reminderText(Reminder(first.item, short, followUp), emptyList(), emptyList(), with).lines()
        assertEquals("Please complete the categorisation of this work item. It misses:", text(0).first())
        assertEquals("Reminder 2/3: this work item is still incomplete. It misses:", text(2).first())
        assertEquals(
            listOf(
                "Last reminder: this work item is still incomplete. It misses:",
                "",
                "- **Priority**: only one `priority::…`",
                "",
                "Please also check that **every** theme concerned is present, at the most precise level.",
                "",
                "The label ~\"to-sort\" is removed automatically once the work item is complete.",
                "No reminder follows: the work item stays flagged with the label ~\"silent\".",
                "",
                "<!-- sorted -->",
            ),
            text(3, settings.copy(noAnswerLabel = "silent", commentMarker = "<!-- sorted -->")),
        )
        assertEquals("Last reminder: this work item is still incomplete. It misses:", text(4).first())
    }

    /** ci-robot R15: one place in three for the older items, at least one; then the new items, the follow-ups, and the rest of the older ones. */
    @Test
    fun sharesTheRun() {
        val new = (1L..5L).map { reminder(it, "2026-03-0${it}T09:00:00Z") }
        val older = (11L..15L).map { reminder(it, "2026-02-${it}T09:00:00Z") }
        val followUps = (21L..23L).map { reminder(it, "2026-01-10T09:00:00Z", followUp = 1) }
        fun share(cap: Int, reminders: List<Reminder> = new + older) =
            reminderShare(reminders, followUps, cap, "2026-03-01").let { (kept, follow) -> kept.map { it.item.number } to follow.map { it.item.number } }
        assertEquals(listOf(1L, 2L, 3L, 4L, 11L, 12L) to emptyList(), share(6))
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L, 11L, 12L, 13L) to listOf(21L), share(9))
        assertEquals(listOf(1L, 11L) to emptyList(), share(2))
        assertEquals(listOf(11L) to emptyList(), share(1))
        assertEquals(emptyList<Long>() to emptyList(), share(0))
        // Without older items the whole cap goes to the new items and the follow-ups; without new ones, the follow-ups come first.
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L) to listOf(21L, 22L), share(7, new))
        assertEquals(listOf(11L, 12L, 13L) to listOf(21L, 22L, 23L), share(6, older))
    }

    /** ci-robot R17: what is left, new and older, the runs it takes, everything reviewed, and the warning when new items are left. */
    @Test
    fun summarisesTheCoverage() {
        val new = (1L..5L).map { reminder(it, "2026-03-0${it}T09:00:00Z") }
        val older = (11L..15L).map { reminder(it, "2026-02-${it}T09:00:00Z") }
        val left = reminderCoverage(new + older, new + older.take(1), 2, 7, 3, "2026-03-01")
        assertEquals(Coverage(0, 4, 2, 7, 2), left)
        assertEquals(
            listOf(
                "Coverage: 4 incomplete work item(s) left to remind (0 created since 2026-03-01, 4 earlier), 2 follow-up(s) postponed, " +
                    "7 write(s) of the dependency run postponed.",
                "At 3 reminder(s) per run: about 2 more run(s) to cover them all.",
            ),
            coverageLines(left, 3, "2026-03-01"),
        )
        val reviewed = reminderCoverage(new, new, 0, 0, 30, "2026-03-01")
        assertEquals(Coverage(0, 0, 0, 0, null), reviewed)
        assertEquals("Every open work item was reviewed.", coverageLines(reviewed, 30, "2026-03-01").last())
        // Writes of the dependency run postponed: not everything was reviewed, and nothing says so.
        assertEquals(1, coverageLines(reminderCoverage(new, new, 0, 4, 30, "2026-03-01"), 30, "2026-03-01").size)
        val faster = reminderCoverage(new + older, new.take(2), 1, 0, 2, "2026-03-01")
        assertEquals(Coverage(3, 5, 1, 0, 4), faster)
        assertEquals(
            listOf(
                "At 2 reminder(s) per run: about 4 more run(s) to cover them all.",
                "Warning: new work items arrive faster than they are reminded: raise --max-reminders.",
            ),
            coverageLines(faster, 2, "2026-03-01").drop(1),
        )
        // A cap of 0 sends nothing: no number of runs.
        assertEquals(2, coverageLines(reminderCoverage(new, emptyList(), 0, 0, 0, "2026-03-01"), 0, "2026-03-01").size)
    }
}
