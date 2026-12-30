package com.skohscripts.hermes.core.product

import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import kotlinx.datetime.LocalDate
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val SERVER = "https://gitlab.example.org/api/v4"
private val STATES = listOf("ready", "doing", "review")

class ProductReleasesTest {
    private fun item(number: Long, milestone: String? = null, open: Boolean = true, state: String? = null, notDelivered: Boolean = false, created: String = "2026-01-05", since: String? = null, due: String? = null) = WorkItem(
        number, "Item $number", if (open) WorkItemState.OPEN else WorkItemState.CLOSED, "", labels = listOfNotNull(state), milestone = milestone,
        milestoneDueDate = due, createdAt = "${created}T08:00:00Z", releaseSince = since, notDelivered = notDelivered,
    )

    private fun source(
        name: String, items: List<WorkItem> = emptyList(), milestones: List<Milestone> = emptyList(), parents: Map<Long, ItemRef> = emptyMap(), listed: Boolean = true,
        lacks: Set<Lack> = emptySet(), moved: Map<Long, ItemRef> = emptyMap(), shares: Boolean = false, project: String = "group/$name",
    ) = ReleaseSource(name, SERVER, project, items, milestones, parents, STATES, listOf("review"), moved, lacks, listed, shares)

    private fun milestone(name: String, number: Long, title: String) = ReleasePart(SERVER, "group/$name", PartKind.MILESTONE, number, title)
    private fun parent(name: String, number: Long) = ReleasePart(SERVER, "group/$name", PartKind.PARENT, number, "Item $number")
    private fun release(vararg parts: ReleasePart, id: Long = 1, dueDate: String? = null, aside: Boolean = false) = ProductRelease(id, "Autumn", parts.toList(), dueDate, aside)
    private fun ReleaseCount.refs() = items.map { "${it.ref}" }

    /** product R29: two numbers joined by dots or one after a "v", the zeros at the end and the case aside; a stage is part of it, and two numbers that differ, or a number alone, are none. */
    @Test
    fun readsAVersionNumber() {
        for (same in listOf("2.0", "v2", "V2.0.0", "Version 2.0", "App 2.0.", "2.0 (v2.0)", "app-2.0", "02.0", "v 2")) assertEquals("2-", versionNumber(same)?.key, same)
        assertEquals("2.0.0", versionNumber("Release 2.0.0 of the app")?.text)
        assertEquals("1.10-", versionNumber("1.10")?.key)
        assertEquals("0.1-", versionNumber("0.1.0")?.key)
        for (candidate in listOf("2.0-rc1", "2.0 RC1", "2.0rc.1")) assertEquals("2-rc1", versionNumber(candidate)?.key, candidate)
        for (none in listOf("", "Phase 8", "Sprint 12", "Backlog", "2.0 and 2.1", "v2.x", "rev2.1b", "10", "app2.0")) assertNull(versionNumber(none)?.key, none)
    }

    /** product R29: the same title or the same version number in two trackers, one open at least; not what a person answered, and what misses in one release is proposed for it. */
    @Test
    fun proposesTheReleasesOfOneName() {
        val app = source("app", listOf(item(1, "Autumn")), listOf(Milestone(1, "v2.0", true), Milestone(2, "1.0", false), Milestone(3, "Phase 4", true), Milestone(4, "3.1", true), Milestone(5, "3.1.0", true)))
        val lib = source("lib", listOf(item(1, "autumn", open = false)), listOf(Milestone(1, "Library 2.0.0", false), Milestone(2, "1.0", false), Milestone(3, "Sprint 4", true)))
        val site = source("site", milestones = listOf(Milestone(9, "2.0", true)))
        fun List<ReleaseProposal>.said() = map { one -> one.name + ": " + one.releases.joinToString { "${it.source.name} ${it.title}" } + (one.to?.let { " to ${it.id}" } ?: "") }
        val proposals = releaseProposals(listOf(app, lib, site), emptyList())
        assertEquals(listOf("2.0: app v2.0, lib Library 2.0.0, site 2.0", "Autumn: app Autumn, lib autumn"), proposals.said().map { it.replace("v2.0:", "2.0:") })
        assertTrue(releaseProposals(listOf(app), emptyList()).isEmpty(), "one tracker")
        assertEquals(emptyList(), releaseProposals(listOf(app, source("lib", milestones = lib.milestones, listed = false)), emptyList()).said(), "a tracker kept out")

        val two = proposals.first()
        val autumn = proposals.last()
        for (aside in listOf(true, false)) assertEquals(listOf(two.name), releaseProposals(listOf(app, lib, site), listOf(release(*autumn.parts.toTypedArray(), aside = aside))).map { it.name }, "answered, aside: $aside")
        // Two of the three are one release: the third is proposed for it, until a person refuses it.
        val kept = release(*two.parts.take(2).toTypedArray(), id = 7)
        assertEquals(7, releaseProposals(listOf(app, lib, site), listOf(kept)).first().to?.id)
        assertEquals(listOf("Autumn"), releaseProposals(listOf(app, lib, site), listOf(kept, release(*two.parts.toTypedArray(), id = 8, aside = true))).map { it.name })
        // Refused without the third, then the third comes: the person never said no to it.
        assertNull(releaseProposals(listOf(app, lib, site), listOf(kept.copy(aside = true))).first().to)
        assertEquals(listOf("Autumn"), releaseProposals(listOf(app, lib, site), listOf(kept, release(two.parts.last(), id = 9))).map { it.name }, "in two releases")
        // A milestone renamed keeps its answer.
        val renamed = source("site", milestones = listOf(Milestone(9, "2.0.0 of the site", true)))
        assertEquals(listOf("Autumn"), releaseProposals(listOf(app, lib, renamed), listOf(release(*two.parts.toTypedArray(), aside = true))).map { it.name })
    }

    /** product R29: milestones of one title or one version number that are all closed, in no product release yet; sure when each tracker that has a milestone has one, one only, under one title. */
    @Test
    fun findsThePastReleases() {
        val app = source("app", milestones = listOf(Milestone(1, "1.0", false), Milestone(2, "1.1", false), Milestone(3, "v1.2", false), Milestone(4, "1.3", false), Milestone(5, "1.4", false), Milestone(6, "1.4.0", false), Milestone(7, "2.0", true)))
        val lib = source("lib", milestones = listOf(Milestone(1, "1.0", false), Milestone(2, "1.1", false), Milestone(3, "1.2", false), Milestone(5, "1.4", false), Milestone(7, "2.0", false), Milestone(8, "0.9", false)))
        val site = source("site", listOf(item(1, "1.0", open = false)), listOf(Milestone(3, "1.2", false), Milestone(5, "1.4", false)))
        fun said(sources: List<ReleaseSource>, vararg known: ProductRelease) = releaseProposals(sources, known.toList(), past = true).map { it.name to it.sure }
        assertEquals(listOf("1.0" to true, "1.1" to false, "v1.2" to false, "1.4" to false), said(listOf(app, lib, site)))
        // A tracker without any milestone, or kept out of the releases, is not waited for.
        assertEquals(listOf("1.0" to true, "1.1" to true, "v1.2" to false, "1.4" to false), said(listOf(app, lib, source("site"))))
        assertEquals(listOf("1.0" to true, "1.1" to true, "v1.2" to false, "1.4" to false), said(listOf(app, lib, source("site", site.items, site.milestones, listed = false))))
        for (aside in listOf(true, false)) assertEquals(listOf("1.1", "v1.2", "1.4"), said(listOf(app, lib, site), release(milestone("app", 1, "1.0"), aside = aside)).map { it.first }, "aside: $aside")
        assertEquals(listOf("2.0"), releaseProposals(listOf(app, lib, site), emptyList()).map { it.name })
    }

    /** product R29: a title that two projects of one group bear and that neither lists is one release at once, unless a person answered for it or none is open. */
    @Test
    fun makesOneReleaseOfASharedMilestone() {
        val app = source("app", listOf(item(1, "Autumn"), item(2, "Winter", open = false)), listOf(Milestone(1, "2.0", true)), shares = true)
        val lib = source("lib", listOf(item(1, "Autumn", open = false), item(2, "Winter", open = false), item(3, "2.0")), shares = true)
        val shared = sharedMilestones(listOf(app, lib), emptyList()).single()
        assertEquals(listOf("app Autumn", "lib Autumn"), shared.map { "${it.source.name} ${it.title}" })
        for (aside in listOf(true, false)) assertTrue(sharedMilestones(listOf(app, lib), listOf(release(shared.first().part, aside = aside))).isEmpty())
        assertTrue(sharedMilestones(listOf(app, source("lib", lib.items, shares = true, project = "other/lib")), emptyList()).isEmpty(), "another group")
        assertTrue(sharedMilestones(listOf(app, source("lib", lib.items)), emptyList()).isEmpty(), "a provider that shares none")
    }

    /** product R30: each work item once, over products drawn at random, against a count that goes up from each work item; the parts of the trackers add up to the total. */
    @Test
    fun countsAnItemOnce() {
        val names = listOf("app", "lib", "site")
        val met = IntArray(4)
        repeat(300) { seed ->
            val random = Random(seed)
            val size = random.nextInt(1, 13)
            val sources = names.map { name ->
                val items = (1L..size).filter { random.nextInt(5) > 0 }.map { item(it, listOf("1.0", "2.0", null).random(random), open = random.nextBoolean(), notDelivered = random.nextInt(6) == 0) }
                // Parents of any tracker, some that no tracker has, and circles.
                val parents = items.filter { random.nextInt(3) > 0 }.associate { it.number to ItemRef(names.random(random), random.nextLong(1, size + 2L)) }
                source(name, items, listOf(Milestone(1, "1.0", true)), parents)
            }
            val all = sources.flatMap { one -> one.items.map { ItemRef(one.name, it.number) to it } }.toMap()
            val raw = sources.flatMap { one -> one.parents.map { (child, to) -> ItemRef(one.name, child) to to } }.toMap().filterValues { it in all }
            fun chain(from: ItemRef, links: Map<ItemRef, ItemRef>): List<ItemRef> = buildList {
                var at = links[from]
                while (at != null && at !in this) {
                    add(at)
                    at = links[at]
                }
            }
            val links = raw.filterKeys { it !in chain(it, raw) }
            val parts = List(random.nextInt(1, 6)) {
                val name = names.random(random)
                when (random.nextInt(3)) {
                    0 -> milestone(name, 1, "1.0")
                    1 -> milestone(name, 0, "2.0")
                    else -> parent(name, random.nextLong(1, size + 1L))
                }
            }.distinct()
            val brought = all.keys.filter { ref ->
                parts.any { part ->
                    val name = part.project.removePrefix("group/")
                    if (part.kind == PartKind.PARENT) (chain(ref, links) + ref).any { it == ItemRef(name, part.number) } else ref.tracker == name && all.getValue(ref).milestone == part.title
                }
            }.filter { !all.getValue(it).notDelivered }
            val expected = brought.filter { ref -> brought.none { ref in chain(it, links) } }.toSet()

            val count = ReleaseCounter(sources).count(release(*parts.toTypedArray()))
            assertEquals(expected, count.items.map { it.ref }.toSet(), "seed $seed")
            assertEquals(count.items.size, count.items.map { it.ref }.toSet().size, "seed $seed")
            assertEquals(count.items.size, count.byTracker.sumOf { it.second.size }, "seed $seed")
            assertEquals(count.parts.sumOf { it.items.size }, count.items.size + count.repeated + count.givenWay, "seed $seed")
            assertEquals(brought.isEmpty(), count.items.isEmpty(), "seed $seed: work that nothing counts")
            listOf(count.items.size, count.repeated, count.givenWay, count.leftOut).forEachIndexed { index, one -> met[index] += one }
        }
        assertTrue(met.all { it > 20 }, "each case is met: ${met.toList()}")
    }

    /** product R30: an epic of one tracker with stories of another one, one of them by its milestone too; the progress is that of all the work items, each in its own workflow. */
    @Test
    fun readsEachItemInItsTracker() {
        val app = source("app", listOf(item(1), item(2, open = false), item(3, state = "review"), item(4, open = false, notDelivered = true)), parents = mapOf(2L to ItemRef("app", 1), 3L to ItemRef("app", 1), 4L to ItemRef("app", 1)))
        val lib = ReleaseSource("lib", SERVER, "group/lib", listOf(item(1, "2.0", state = "wip"), item(2, "2.0", state = "wip")), listOf(Milestone(1, "2.0", true)), mapOf(1L to ItemRef("app", 1)), listOf("wip"))
        val count = ReleaseCounter(listOf(app, lib)).count(release(parent("app", 1), milestone("lib", 1, "2.0")))
        assertEquals(listOf("app#2", "app#3", "lib#1", "lib#2"), count.refs())
        assertEquals(listOf(2, 1, 3), listOf(count.done, count.closed, count.open))
        // 1, then 3/4 of the way in app, then half of the way twice in lib.
        assertEquals(69, count.progressPercent)
        assertEquals(listOf(1, 0, 1), listOf(count.repeated, count.givenWay, count.leftOut))
        assertEquals(listOf("app" to 2, "lib" to 2), count.byTracker.map { (one, items) -> one.name to items.size })
        // The epic alone in its milestone gives way to a child that the other part brings.
        val alone = source("app", listOf(item(1, "Epics"), item(2)), parents = mapOf(2L to ItemRef("app", 1)))
        val both = ReleaseCounter(listOf(alone)).count(release(milestone("app", 0, "Epics"), parent("app", 2)))
        assertEquals(listOf("app#2"), both.refs())
        assertEquals(1, both.givenWay)
    }

    /** product R30: a milestone renamed or closed stays with its work items; one that is gone, a tracker kept out or no longer listed and one never read bring nothing and say why; a parent that moved is followed. */
    @Test
    fun saysWhatAPartBecame() {
        val app = source("app", listOf(item(1, "2.0 LTS"), item(2, "Old")), listOf(Milestone(1, "2.0 LTS", false)), moved = mapOf(9L to ItemRef("lib", 3)))
        val lib = source("lib", listOf(item(3), item(4)), parents = mapOf(4L to ItemRef("lib", 3)))
        val sources = listOf(app, lib, source("site", listOf(item(1, "2.0")), listed = false), source("docs", lacks = setOf(Lack.NEVER_READ)))
        val parts = arrayOf(milestone("app", 1, "2.0"), milestone("app", 8, "Gone"), milestone("app", 0, "Older"), parent("app", 9), parent("app", 77), milestone("site", 0, "2.0"), milestone("gone", 1, "2.0"), milestone("docs", 1, "2.0"))
        val count = ReleaseCounter(sources).count(release(*parts))
        assertEquals(
            // In the order of the product, what it no longer lists last.
            listOf(PartState.COUNTED, PartState.GONE, PartState.GONE, PartState.COUNTED, PartState.GONE, PartState.KEPT_OUT, PartState.NEVER_READ, PartState.NO_TRACKER),
            count.parts.map { it.state },
        )
        assertEquals("2.0 LTS", count.parts.first().title)
        assertEquals(listOf("app#1", "lib#4"), count.refs())
        assertEquals(listOf("docs" to Lack.NEVER_READ), count.lacks)
        // A hierarchy that was not read matters to a parent only, whichever tracker it is.
        val unread = listOf(app, source("lib", lib.items, lacks = setOf(Lack.HIERARCHY, Lack.LINKS)))
        assertEquals(emptyList(), ReleaseCounter(unread).count(release(milestone("app", 1, "2.0"))).lacks)
        assertEquals(listOf("lib" to Lack.HIERARCHY, "lib" to Lack.LINKS), ReleaseCounter(unread).count(release(parent("app", 1))).lacks)
        assertEquals(emptyList(), ReleaseCounter(sources).count(release()).items)
    }

    /** product R30: the due date given by hand, else the latest of the milestones, that of a group from its work items, and those that have none. */
    @Test
    fun takesTheLatestDueDate() {
        val app = source("app", listOf(item(1, "Autumn", due = "2026-10-20")), listOf(Milestone(1, "2.0", true, dueDate = "2026-09-01"), Milestone(2, "2.1", true)))
        val parts = arrayOf(milestone("app", 1, "2.0"), milestone("app", 2, "2.1"), milestone("app", 0, "Autumn"))
        val counter = ReleaseCounter(listOf(app))
        val latest = assertNotNull(counter.count(release(*parts)).due)
        assertEquals("2026-10-20" to "Autumn", "${latest.date}" to latest.from?.title)
        assertEquals(listOf("2.1"), counter.count(release(*parts)).undated.map { it.title })
        val given = assertNotNull(counter.count(release(*parts, dueDate = "2026-08-01")).due)
        assertEquals("2026-08-01" to null, "${given.date}" to given.from)
        assertNull(counter.count(release(parts[1])).due)
    }

    /** product R69: from the start of a milestone, else the first day recorded; those there that day by the entry of their milestone or their creation, the others by the day they were seen; no figure before a record nor over nothing. */
    @Test
    fun measuresTheScopeGrowth() {
        val today = LocalDate(2026, 3, 18)
        val first = LocalDate(2026, 3, 2)
        fun app(start: String?) = source(
            "app",
            // 1 left its milestone and came back after the first record: it was there that day all the same, since its creation.
            listOf(item(1, "2.0", since = "2026-03-09", created = "2026-01-10"), item(2, "2.0", since = "2026-02-20"), item(3, "2.0", since = "2026-02-01"), item(4, created = "2026-01-01"), item(5)),
            listOf(Milestone(1, "2.0", true, startDate = start)), mapOf(5L to ItemRef("app", 4)),
        )
        val seen = mapOf(ItemRef("app", 1) to first, ItemRef("app", 2) to first, ItemRef("app", 3) to LocalDate(2026, 3, 9))
        fun growth(start: String?, firstDay: LocalDate? = first) = releaseGrowth(ReleaseCounter(listOf(app(start))).count(release(milestone("app", 1, "2.0"), parent("app", 4))), firstDay, seen, today)
        assertNull(growth(null, firstDay = null))
        // 3 was seen a week later, whatever its milestone says, and 5 is seen today.
        val unstarted = assertNotNull(growth(null))
        assertEquals(listOf("2026-03-02", 2, 2, 100), listOf("${unstarted.start}", unstarted.added, unstarted.initial, unstarted.percent))
        val started = assertNotNull(growth("2026-02-01"))
        assertEquals(listOf("2026-02-01", 3, 1, 300), listOf("${started.start}", started.added, started.initial, started.percent))
        assertNull(assertNotNull(growth("2025-12-01")).percent)
    }
}
