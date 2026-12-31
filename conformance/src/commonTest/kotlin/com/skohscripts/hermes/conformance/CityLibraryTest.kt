package com.skohscripts.hermes.conformance

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CityLibraryTest {
    private val thursday = CityLibrary(LocalDate(2026, 12, 31))

    /** The days on which the demo is started: a Monday, a Saturday, a 17 August, a 26 November and a 29 February. */
    private val starts = listOf("2027-02-01", "2027-05-15", "2027-08-17", "2027-11-26", "2028-02-29").map(LocalDate::parse)

    private fun CityLibrary.sides() = listOf(website, mobile, cards)

    private fun List<WorkItem>.open() = filter { it.state == WorkItemState.OPEN }

    /** demo R1: 440 work items in three trackers, their releases, and 18 requests whose links are in each state. */
    @Test
    fun holdsWhatTheSpecCounts() {
        val (website, mobile, cards) = thursday.sides()
        assertEquals(listOf(250, 150, 40), listOf(website, mobile, cards).map { it.items.size })
        assertEquals(listOf(52, 30, 8), listOf(website, mobile, cards).map { it.items.open().size })
        assertEquals((0..10).map { "1.$it" } + listOf("2.0", "2.1"), website.milestones.map { it.title })
        assertEquals((3..10).map { "1.$it" } + listOf("2.0", "2.1"), mobile.milestones.map { it.title })
        assertEquals(listOf("3.0"), cards.milestones.map { it.title })
        for (side in listOf(website, mobile)) for (one in side.milestones.filter { !it.open }) {
            assertTrue(side.items.count { it.milestone == one.title } in 8..14, "${side.project} ${one.title}")
            assertTrue(side.items.none { it.milestone == one.title && it.state == WorkItemState.OPEN }, "${side.project} ${one.title}")
        }
        fun of(side: CityLibrary.Side, release: String?) = side.items.filter { it.milestone == release }
        assertEquals(listOf(26 to 15, 16 to 9), listOf(website, mobile).map { of(it, "2.0").run { size to open().size } })
        assertEquals(listOf(12, 6), listOf(website, mobile).map { of(it, "2.1").open().size })
        assertEquals(8, of(cards, "3.0").open().size)
        // Without a release: the payments of the last weeks, and the old ideas.
        val recent = "${thursday.day(20)}"
        assertEquals(listOf(25 to 5, 15 to 3), listOf(website, mobile).map { of(it, null).open().run { size to count { one -> one.createdAt!! >= recent } } })
        assertTrue(listOf(website, mobile).flatMap { of(it, null).open() }.filter { it.createdAt!! >= recent }.all { "theme:payments" in it.labels })

        assertEquals((4021L..4038L).toList(), thursday.requests.map { it.first.id })
        assertEquals(14, thursday.links.size)
        // Each link is that of a work item that exists.
        assertTrue(thursday.links.all { link -> link.workItems.isNotEmpty() })
    }

    /** demo R2: no title twice in a tracker, and a description of one to four sentences for each work item that is open or was closed in the last 8 weeks. */
    @Test
    fun everyTitleIsItsOwn() {
        val wrong = mutableListOf<String>()
        for (side in thursday.sides()) {
            assertEquals(emptyMap(), side.items.groupBy { it.title.lowercase() }.filter { it.value.size > 1 }.mapValues { it.value.size }, side.project)
            val since = "${thursday.day(40)}"
            for (one in side.items) {
                assertTrue(one.title.length in 12..90 && one.title.none { it == '{' || it == '|' } && '{' !in one.description, one.title)
                if (one.state == WorkItemState.CLOSED && one.closedAt!! < since) continue
                val sentences = one.description.substringBefore("\n\n## ").split(Regex("""(?<=[.?!])\s+""")).count { it.isNotBlank() }
                if (sentences !in 1..4) wrong += "${side.project} #${one.number} ${one.title}: $sentences sentences"
            }
        }
        assertEquals(emptyList(), wrong)
        val shared = thursday.website.items.map { it.title }.intersect(thursday.mobile.items.map { it.title }.toSet())
        assertEquals(setOf("Send a reminder two days before a loan is due"), shared)
    }

    /** demo R4: on any start day the same project, in working days: nothing after the start, nothing on a weekend. */
    @Test
    fun countsFromTheDayItStarts() {
        fun WorkItem.days(of: CityLibrary): List<Any?> {
            // How many working days back: the same number for each start.
            val back = (-90..560).associateBy { "${of.day(it)}" }
            fun ago(day: String?) = day?.let { back.getValue(it.take(10)) }
            return listOf(number, title, state, labels, milestone, assignees, ago(createdAt), ago(updatedAt), ago(closedAt), ago(dueDate), ago(milestoneDueDate))
        }
        val first = thursday.sides().map { side -> side.items.map { it.days(thursday) } }
        for (start in starts) {
            val library = CityLibrary(start)
            assertEquals(first, library.sides().map { side -> side.items.map { it.days(library) } }, "$start")
            for (side in library.sides()) {
                val past = side.items.flatMap { listOfNotNull(it.createdAt, it.updatedAt, it.closedAt) } + side.histories.values.flatMap { it.first + it.second }.map { it.createdAt }
                for (at in past) {
                    val day = LocalDate.parse(at.take(10))
                    assertTrue(day < start && day.dayOfWeek.isoDayNumber <= 5, "$start: $at")
                }
                for (one in side.items) {
                    // What happened to a work item is in order, and its labels are what its history leaves.
                    val (labels, milestone) = side.histories.getValue(one.number)
                    val days = labels.map { it.createdAt }
                    assertEquals(days.sorted(), days, "$start: ${side.project} #${one.number}")
                    val left = labels.fold(emptySet<String>()) { kept, event -> if (event.added) kept + event.name else kept - event.name }
                    val told = one.labels.toSet() - "to-raise"
                    assertEquals(told, if (one.state == WorkItemState.OPEN) left else left.filter { !it.startsWith("state::") }.toSet(), "$start: ${side.project} #${one.number}")
                    assertEquals(one.milestone, milestone.singleOrNull()?.name)
                }
            }
        }
    }

    /** demo R12: the addresses are those of nobody, and the people are those of the spec. */
    @Test
    fun namesNothingReal() {
        val requests = thursday.requests.map { it.first }
        val texts = thursday.sides().flatMap { it.items }.flatMap { listOf(it.title, it.description, it.webUrl) } + requests.flatMap { listOf(it.subject, it.description) }
        val hosts = texts.flatMap { text -> Regex("""https?://([^/\s)]+)""").findAll(text).map { it.groupValues[1] } }.toSet()
        assertEquals(setOf("gitlab.example.org", "github.example.org", "requests.example.org"), hosts)
        assertTrue(texts.none { '@' in it }, texts.firstOrNull { '@' in it })
        assertEquals(listOf("Ana Lopes", "Ben Carter", "Cleo Marsh", "Dan Novak", "Eva Strand"), CityLibrary.TEAM.map { it.name })
        assertEquals(listOf("Ida Winter", "Tomas Berg", "Ana Lopes"), CityLibrary.CARD_TEAM.map { it.name })
        assertEquals(setOf("Riverside", "Old Mill", "Harbour", "Hilltop"), requests.map { it.customFields.getValue("Customer") }.toSet())
    }
}
