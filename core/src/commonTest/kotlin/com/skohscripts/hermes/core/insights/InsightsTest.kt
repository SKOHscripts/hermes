package com.skohscripts.hermes.core.insights

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.product.ItemLink
import com.skohscripts.hermes.core.product.ItemRef
import com.skohscripts.hermes.core.product.LinkKind
import com.skohscripts.hermes.core.product.LinkedTracker
import com.skohscripts.hermes.core.product.crossLinks
import com.skohscripts.hermes.core.profile.Access
import com.skohscripts.hermes.core.profile.InsightSettings
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.parseProfile
import kotlin.test.Test
import kotlin.test.assertEquals

class InsightsTest {
    /** insights R6: an insight leaves by itself when what it says no longer holds. */
    @Test
    fun leavesWhenItNoLongerHolds() {
        val held = listOf(item(2, 1), item(3, 1), item(4, 1))
        assertEquals(listOf("HOLDS #1: #2,#3,#4"), said(held + item(1)))
        assertEquals(emptyList(), said(held + item(1, inProgress = true)))
        assertEquals(emptyList(), said(held + item(1, closed = "2026-12-26")))
        assertEquals(emptyList(), said(held.drop(1) + item(1) + item(2)))
    }

    /** insights R6: a work item that holds others and is marked as postponed makes one insight, not two; without the first fact, the second is said. */
    @Test
    fun joinsTwoFacts() {
        val chain = listOf(item(30, postponed = "deferred"), item(220, 30), item(221, 220), item(222, 221), item(223, 222))
        val one = facts(chain, TODAY).single()
        assertEquals(Fact.HOLDS, one.fact)
        assertEquals("deferred", one.about.single().postponed)
        assertEquals(4, one.figure)
        assertEquals(listOf("BLOCKER_POSTPONED #30: #220"), said(chain, kinds = setOf(InsightKind.K2)))
        assertEquals(listOf("BLOCKER_POSTPONED #30: #220"), said(chain, holdsAtLeast = 5))
        // A release that ends before asks for something else: it stays an insight of its own.
        val planned = listOf(item(1, due = "2026-12-01"), item(2, 1, due = "2026-10-01"), item(3, 1), item(4, 1))
        assertEquals(listOf("HOLDS #1: #2,#3,#4", "RELEASE_ENDS_BEFORE #1: #2"), said(planned))
    }

    /** insights R15: the links are read over the whole product, so a chain over two trackers is one insight, with the figure of each. */
    @Test
    fun groupsTheTrackers() {
        val holder = ItemRef("wip", 81)
        fun held(tracker: String, number: Long, by: ItemRef = holder) = item(number, tracker = tracker, waitsFor = listOf(by))
        val items = listOf(item(81, tracker = "wip"), held("hermes", 1), held("hermes", 2, ItemRef("hermes", 1)), held("kairos", 1), held("kairos", 2), held("kairos", 3))
        val one = facts(items, TODAY).single()
        assertEquals(5, one.figure)
        assertEquals(mapOf<String?, Int>("hermes" to 2, "kairos" to 3), one.byTracker)
        assertEquals("kairos#1", "${one.others[1].ref}")
        // The same number in two trackers is not the same work item.
        assertEquals(emptyList(), said(listOf(item(81, tracker = "lib")) + items.drop(1)))
    }

    /**
     * insights R15: in a product of several trackers what waits for what comes from its links: a blocker of another tracker, one that only
     * the tracker holds. One that the page does not read makes wait as long as it is open.
     */
    @Test
    fun readsTheLinksOfTheProduct() {
        val given = parseProfile(PROFILE)
        val names = listOf("app", "lib", "web")
        fun address(name: String, number: Long) = "https://gitlab.example.org/group/$name/-/issues/$number"
        fun open(name: String, number: Long, section: String = "") = WorkItem(number, "Work $number", WorkItemState.OPEN, address(name, number), section)
        fun waits(number: Long, name: String, blocker: Long, state: WorkItemState? = null) = ItemLink(number, LinkKind.BLOCKED_BY, address(name, blocker), state = state)
        val cached = mapOf(
            "app" to listOf(open("app", 1), open("app", 2), open("app", 3), open("app", 4), open("app", 5)),
            "lib" to listOf(open("lib", 1, "## Blocked by\n\n- ${address("app", 1)}\n")),
            "web" to listOf(open("web", 7), open("web", 8).copy(state = WorkItemState.CLOSED)),
        )
        val kept = mapOf("app" to listOf(waits(2, "app", 1), waits(3, "web", 7), waits(4, "web", 8), waits(5, "other", 9, WorkItemState.OPEN)))
        val link = Regex("/-/issues/(\\d+)")
        val requests = Regex("requests\\.example\\.org/issues/(\\d+)")
        val profiles = names.associateWith { given.copy(deliveryTracker = given.deliveryTracker.copy(name = it, project = "group/$it")) }
        val links = crossLinks(names.map { LinkedTracker(profiles.getValue(it), link, requests, cached.getValue(it), kept[it].orEmpty()) })
        fun read(name: String, linked: Boolean = true) =
            insightItems(cached.getValue(name), profiles.getValue(name), name, link, requests, links.getValue(name), linked, together = setOf("app", "lib"))
        val items = read("app") + read("lib")
        assertEquals(listOf("HOLDS app#1: app#2,lib#1"), said(items, holdsAtLeast = 2))
        // web#7 is open, web#8 is closed and other#9 is open: the page reads none of the three.
        assertEquals(listOf(false, false, true, false, true), items.take(5).map { it.requests })
        assertEquals(emptyList(), read("app", linked = false).flatMap { it.blockers })
    }

    /** insights R15: the work items of a tracker that is only followed are marked so, but for those that a person took in "To do", with a profile that names what waits for what or not. */
    @Test
    fun marksWhatIsFollowed() {
        val given = parseProfile(PROFILE)
        val items = listOf(WorkItem(1, "One", WorkItemState.OPEN, "https://tracker.example/1"), WorkItem(2, "Two", WorkItemState.OPEN, "https://tracker.example/2"), WorkItem(3, "Three", WorkItemState.CLOSED, "https://tracker.example/3"))
        fun read(followed: Boolean, profile: Profile = given) = insightItems(items, profile, "lib", Regex("/-/issues/(\\d+)"), Regex("requests/(\\d+)"), taken = setOf(ItemRef("lib", 2)), followed = followed).map { it.followed }
        assertEquals(listOf(true, false, true), read(followed = true))
        assertEquals(listOf(true, false, true), read(followed = true, given.copy(dependencies = null)))
        assertEquals(listOf(false, false, false), read(followed = false))
    }

    /** insights R15, R17: a kind that needs two trackers is no kind of a product of one, and a kind that the profile hides is none. */
    @Test
    fun hidesTheKindsOfSeveralTrackers() {
        assertEquals(InsightKind.entries.toSet() - InsightKind.K3, InsightSettings().kinds(1))
        assertEquals(InsightKind.entries.toSet(), InsightSettings().kinds(2))
        assertEquals(setOf(InsightKind.K2), InsightSettings(hidden = InsightKind.entries.map { it.name } - "K2").kinds(2))
    }

    /** insights R18: each kind that predicts has a control, and what it was worth on public projects passes the gate for every chance that it is shown for. */
    @Test
    fun everyPredictingKindHasAControl() {
        assertEquals(publicWorth.keys + InsightKind.K4, InsightKind.entries.filter { it.predicts }.toSet())
        assertEquals(emptyMap(), publicWorth.filterValues { !it.passes })
        assertEquals(Right(80, 100) to Right(51, 100), publicWorth.getValue(InsightKind.K10).let { it.sign.of100 to it.control.of100 })
        assertEquals(emptyList(), (0 until UNLIKELY).filterNot { publicLate(it).passes })
        assertEquals(listOf(Right(69, 100), Right(52, 100), Right(34, 100)), listOf(publicLate(32).sign, publicLate(33).sign, publicLate(33).control))
    }

    /** insights R17: without the headings of the blocked-by section, or on a GitHub repository where HERMES does not write it, what holds what is not known. */
    @Test
    fun saysWhyTheLinksAreNotKnown() {
        val profile = parseProfile(PROFILE)
        assertEquals(null, profile.linksUnread())
        assertEquals(LinksUnread.NOT_DESCRIBED, profile.copy(dependencies = null).linksUnread())
        assertEquals(LinksUnread.NOT_DESCRIBED, profile.copy(dependencies = profile.dependencies!!.copy(headings = emptyList())).linksUnread())
        fun github(access: Access) = profile.copy(deliveryTracker = profile.deliveryTracker.copy(provider = "github", access = access))
        assertEquals(LinksUnread.NOT_KEPT, github(Access.READ).linksUnread())
        assertEquals(null, github(Access.WRITE).linksUnread())
        assertEquals(LinksUnread.NOT_KEPT, github(Access.WRITE).copy(dependencies = null).linksUnread())
        // A refresh reads them in a product of several trackers; the profile still says whether they block.
        assertEquals(null, github(Access.READ).linksUnread(kept = true))
        assertEquals(LinksUnread.NOT_DESCRIBED, github(Access.READ).copy(dependencies = null).linksUnread(kept = true))
    }
}
