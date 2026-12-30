package com.skohscripts.hermes.core.insights

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.product.ItemRef
import com.skohscripts.hermes.core.product.alike
import com.skohscripts.hermes.core.product.sameWorks
import com.skohscripts.hermes.core.profile.Access
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.profile.parseProfile
import kotlin.test.Test
import kotlin.test.assertEquals

internal const val TODAY = "2026-12-27"

/** A work item of the tracker `app` that nothing holds, unless told otherwise. */
internal fun item(
    number: Long,
    vararg blockers: Long,
    tracker: String? = null,
    title: String = "Work $number",
    due: String? = null,
    closed: String? = null,
    created: String? = "2026-12-01T08:00:00Z",
    description: String = "",
    notDelivered: Boolean = false,
    postponed: String? = null,
    inProgress: Boolean = false,
    requests: Boolean = false,
    blocked: Boolean = false,
    finished: Boolean = false,
    waitsFor: List<ItemRef> = blockers.map { ItemRef(tracker, it) },
) = InsightItem(
    ItemRef(tracker, number),
    WorkItem(
        number, title, if (closed == null) WorkItemState.OPEN else WorkItemState.CLOSED, "https://tracker.example/$number", description,
        milestone = due?.let { "Release of $it" }, milestoneDueDate = due, createdAt = created, closedAt = closed, notDelivered = notDelivered,
    ),
    inProgress = inProgress, lifted = closed != null || finished, requests = requests, blocked = blocked, postponed = postponed, blockers = waitsFor,
)

/** The work items that are one work, as the application finds them for the facts (product R21). */
internal fun sameIn(items: List<InsightItem>, refused: Set<Set<ItemRef>> = emptySet(), same: List<Set<ItemRef>> = emptyList()): List<Set<ItemRef>> =
    items.associate { it.ref to it.item }.let { sameWorks(alike(it, it.keys), it, refused, same) }

/** What the facts say, short: the fact, what it is about and the others, by reference. */
internal fun said(items: List<InsightItem>, holdsAtLeast: Int = 3, kinds: Set<InsightKind> = InsightKind.entries.toSet()) =
    facts(items, TODAY, holdsAtLeast, kinds, sameIn(items)).map { "${it.fact} ${it.about.joinToString(",") { one -> "${one.ref}" }}: ${it.others.joinToString(",") { one -> "${one.ref}" }}" }

class InsightKindsTest {
    /** insights R18: K1 counts the open work items held directly or by a chain, from 3; one less, one closed or one finished, and it says nothing. */
    @Test
    fun holdsTheOthers() {
        val chain = listOf(item(1), item(2, 1), item(3, 2), item(4, 3))
        assertEquals(listOf("HOLDS #1: #2,#3,#4"), said(chain))
        assertEquals(emptyList(), said(chain.dropLast(1)))
        assertEquals(listOf("HOLDS #1: #2,#3"), said(chain.dropLast(1), holdsAtLeast = 2))
        assertEquals(emptyList(), said(chain.dropLast(1) + item(4, 3, closed = "2026-12-20")))
        // One whose development is finished holds nothing, and nothing holds it.
        assertEquals(emptyList(), said(chain.dropLast(1) + item(4, 3, finished = true)))
        assertEquals(emptyList(), said(listOf(item(1, finished = true)) + chain.drop(1)))
        // Each one counts once, however many ways lead to it; those that wait for it alone can start as soon as it is done.
        val both = facts(listOf(item(1), item(2, 1), item(3, 1), item(4, 2, 3), item(5, 1, requests = true)), TODAY).single()
        assertEquals(4, both.figure)
        assertEquals(2, both.freed)
        // One that is put off is held as the others are, and does not start once it is free.
        val putOff = facts(listOf(item(1), item(2, 1), item(3, 1), item(4, 1, postponed = "deferred")), TODAY).single()
        assertEquals(3, putOff.figure)
        assertEquals(2, putOff.freed)
    }

    /**
     * insights R15: of a tracker that is only followed, the facts say what concerns the work items of the others: what these wait for there, and what is done there. What its team holds up, plans or leaves
     * open is its own affair.
     */
    @Test
    fun saysOfAFollowedTrackerWhatConcernsTheOthers() {
        fun theirs(number: Long, vararg blockers: Long, by: List<ItemRef> = blockers.map { ItemRef("lib", it) }, due: String? = null, closed: String? = null, postponed: String? = null, notDelivered: Boolean = false) =
            item(number, tracker = "lib", waitsFor = by, due = due, closed = closed, postponed = postponed, notDelivered = notDelivered).copy(followed = true)
        fun ours(number: Long, vararg blockers: Long, by: List<ItemRef> = blockers.map { ItemRef("lib", it) }, due: String? = null, closed: String? = null) =
            item(number, tracker = "app", waitsFor = by, due = due, closed = closed)
        val waiting = (1L..3L).map { ours(it, 1) }
        // K1: three of ours, and what its team holds there with them is not counted.
        val held = facts(listOf(theirs(1), theirs(2, 1)) + waiting, TODAY).single()
        assertEquals(Triple(Fact.HOLDS, 3, 3), Triple(held.fact, held.figure, held.freed))
        assertEquals(mapOf<String?, Int>("app" to 3), held.byTracker)
        assertEquals(emptyList(), said(listOf(theirs(1), theirs(2, 1), theirs(3, 1), theirs(4, 1)) + waiting.take(2)))
        // One of ours holds theirs as it holds the others.
        assertEquals(listOf("HOLDS app#9: lib#2,lib#3,lib#4"), said(listOf(ours(9)) + (2L..4L).map { theirs(it, by = listOf(ItemRef("app", 9))) }))
        // K2: what waits is ours, or nothing is said.
        val (soon, later) = "2027-01-15" to "2027-02-15"
        assertEquals(listOf("RELEASE_ENDS_BEFORE lib#1: app#2"), said(listOf(theirs(1, due = later), theirs(3, 1, due = soon), ours(2, 1, due = soon))))
        assertEquals(emptyList(), said(listOf(ours(1, due = later), theirs(2, by = listOf(ItemRef("app", 1)), due = soon))))
        assertEquals(listOf("BLOCKER_POSTPONED lib#1: app#2"), said(listOf(theirs(1, postponed = "later"), theirs(3, 1), ours(2, 1))))
        assertEquals(listOf("BLOCKER_NOT_DONE lib#1: app#2"), said(listOf(theirs(1, closed = "2026-12-20", notDelivered = true), theirs(3, 1), ours(2, 1))))
        assertEquals(emptyList(), said(listOf(theirs(1, 2), theirs(2, 1))))
        assertEquals(listOf("CIRCLE lib#1,app#2: "), said(listOf(theirs(1, by = listOf(ItemRef("app", 2))), ours(2, 1))))
        // K3: what is done there may close ours, and the other way round asks for nothing here.
        fun twins(vararg items: InsightItem) = facts(items.toList(), TODAY, same = listOf(items.map { it.ref }.toSet())).map { one -> one.about.map { "${it.ref}" } to one.others.map { "${it.ref}" } }
        assertEquals(listOf(listOf("app#2") to listOf("lib#1")), twins(theirs(1, closed = "2026-12-20"), ours(2)))
        assertEquals(emptyList(), twins(theirs(1), ours(2, closed = "2026-12-20")))
    }

    /** insights R18: K1 is about a work item that can be taken: neither in progress, nor waiting for a work item, a request or its blocked state. */
    @Test
    fun leavesOutWhatWaits() {
        val held = listOf(item(2, 1), item(3, 1), item(4, 1))
        assertEquals(listOf("HOLDS #1: #2,#3,#4"), said(listOf(item(1)) + held))
        assertEquals(emptyList(), said(listOf(item(1, inProgress = true)) + held))
        assertEquals(emptyList(), said(listOf(item(1, requests = true)) + held))
        assertEquals(emptyList(), said(listOf(item(1, blocked = true)) + held))
        // It counts among those held by the one it waits for; a blocker that was not read holds it too.
        assertEquals(listOf("HOLDS #9: #1,#2,#3,#4"), said(listOf(item(1, 9)) + held + item(9)))
        assertEquals(emptyList(), said(listOf(item(1, 9)) + held))
        assertEquals(listOf("HOLDS #1: #2,#3,#4"), said(listOf(item(1, 9, 1)) + held + item(9, closed = "2026-12-20")))
    }

    /** insights R18: K2 says a release that ends before the one of the open blocker, by their due days, and nothing without them. */
    @Test
    fun saysThatAReleaseEndsBefore() {
        fun planned(waiting: String?, blocker: String?) = said(listOf(item(8, due = blocker), item(9, 8, due = waiting)))
        assertEquals(listOf("RELEASE_ENDS_BEFORE #8: #9"), planned("2026-10-01", "2026-10-02"))
        assertEquals(emptyList(), planned("2026-10-02", "2026-10-02"))
        assertEquals(emptyList(), planned(null, "2026-10-02"))
        assertEquals(emptyList(), planned("2026-10-01", null))
        // One line for all those that wait for the same one, and only for those it delays.
        assertEquals(
            listOf("RELEASE_ENDS_BEFORE #8: #9,#10"),
            said(listOf(item(8, due = "2026-12-01"), item(9, 8, due = "2026-10-01"), item(10, 8, due = "2026-11-01"), item(11, 8, due = "2026-12-01")), kinds = setOf(InsightKind.K2)),
        )
        assertEquals(emptyList(), said(listOf(item(8, due = "2026-12-01", closed = "2026-09-01"), item(9, 8, due = "2026-10-01"))))
    }

    /** insights R18: K2 says a blocker marked as postponed when what waits for it is not. */
    @Test
    fun saysThatABlockerIsPostponed() {
        assertEquals(listOf("BLOCKER_POSTPONED #8: #9"), said(listOf(item(8, postponed = "deferred"), item(9, 8))))
        assertEquals(emptyList(), said(listOf(item(8, postponed = "deferred"), item(9, 8, postponed = "deferred"))))
        assertEquals(emptyList(), said(listOf(item(8, postponed = "deferred", closed = "2026-12-20"), item(9, 8))))
        assertEquals(emptyList(), said(listOf(item(8), item(9, 8, postponed = "deferred"))))
    }

    /** insights R18: K2 says a blocker that was closed without being done, not one that was done. */
    @Test
    fun saysThatABlockerWasNotDone() {
        assertEquals(listOf("BLOCKER_NOT_DONE #8: #9"), said(listOf(item(8, closed = "2026-12-20", notDelivered = true), item(9, 8))))
        assertEquals(emptyList(), said(listOf(item(8, closed = "2026-12-20"), item(9, 8))))
        assertEquals(emptyList(), said(listOf(item(8, closed = "2026-12-20", notDelivered = true), item(9, 8, closed = "2026-12-21"))))
    }

    /** insights R18: K2 says the work items that wait for each other, each circle once, without those that wait behind. */
    @Test
    fun saysThatWorkItemsWaitForEachOther() {
        assertEquals(listOf("CIRCLE #4,#5,#6: "), said(listOf(item(4, 5), item(5, 6), item(6, 4), item(7, 6))))
        assertEquals(listOf("CIRCLE #1,#2: ", "CIRCLE #3,#4: "), said(listOf(item(1, 2), item(2, 1), item(3, 4, 1), item(4, 3))))
        assertEquals(emptyList(), said(listOf(item(4, 5), item(5, 6), item(6, 4, closed = "2026-12-20"))))
        // A work item that names itself waits for nothing.
        assertEquals(emptyList(), said(listOf(item(4, 4))))
    }

    /** insights R18: K3 says the open work item whose twin of another tracker is done for a day, by the texts, created within 30 days, or as a person said; a refusal silences it. */
    @Test
    fun saysWhatIsDoneElsewhere() {
        fun twins(open: InsightItem, vararg done: InsightItem) = said(listOf(open) + done)
        val open = item(12, tracker = "app", title = "Move the CI to Node 20", created = "2026-12-01T08:00:00Z")
        fun done(title: String = "move the ci to Node-20", closed: String = "2026-12-26T10:00:00Z", created: String = "2026-11-01T08:00:00Z", notDelivered: Boolean = false, tracker: String = "lib", description: String = "") =
            item(7, tracker = tracker, title = title, closed = closed, created = created, notDelivered = notDelivered, description = description)
        assertEquals(listOf("DONE_ELSEWHERE app#12: lib#7"), twins(open, done()))
        // Done today, created 31 days apart, not done, in the same tracker, another title.
        assertEquals(emptyList(), twins(open, done(closed = "2026-12-27T01:00:00Z")))
        assertEquals(emptyList(), twins(open, done(created = "2026-10-31T08:00:00Z")))
        assertEquals(emptyList(), twins(open, done(notDelivered = true)))
        assertEquals(emptyList(), twins(open, done(tracker = "app")))
        assertEquals(emptyList(), twins(open, done(title = "Draw the stations on a map")))
        // One that was moved is the same work item, not the same work.
        assertEquals(emptyList(), twins(open, done(created = "2026-12-01T08:00:00Z")))
        assertEquals(listOf("DONE_ELSEWHERE app#12: lib#7"), twins(open, done(created = "2026-12-01T08:00:00Z", description = "Another text")))
        // A title of one word, or that a tracker uses again and again, says nothing.
        assertEquals(emptyList(), said(listOf(item(12, tracker = "app", title = "Release"), done(title = "Release"))))
        val monthly = (1L..6L).map { item(it, tracker = "app", title = "Monthly review", closed = "2026-12-0$it") }
        fun review(count: Int) = said(monthly.take(count) + item(9, tracker = "app", title = "Monthly review") + item(7, tracker = "lib", title = "Monthly review", closed = "2026-12-20", created = "2026-11-20T08:00:00Z"))
        assertEquals(listOf("DONE_ELSEWHERE app#9: lib#7"), review(4))
        assertEquals(emptyList(), review(5))
        // Its development finished, it has nothing to take from the other any more.
        assertEquals(emptyList(), said(listOf(item(12, tracker = "app", title = "Move the CI to Node 20", finished = true), done())))
        // One done in two trackers makes one line.
        assertEquals(listOf("DONE_ELSEWHERE app#12: lib#7,web#7"), twins(open, done(), done(tracker = "web")))
        // What a person said comes first: refused, it is silent; confirmed, it speaks, whatever the days and the texts.
        val pair = setOf(open.ref, done().ref)
        fun said(vararg items: InsightItem, refused: Set<Set<ItemRef>> = emptySet(), same: List<Set<ItemRef>> = emptyList()) = facts(items.toList(), TODAY, same = sameIn(items.toList(), refused, same)).size
        assertEquals(0, said(open, done(), refused = setOf(pair)))
        assertEquals(1, said(open, done(title = "Draw the stations on a map", created = "2026-01-01T08:00:00Z"), same = listOf(pair)))
        assertEquals(1, said(open, done(created = "2026-12-01T08:00:00Z"), same = listOf(pair)))
    }

    /** insights R18: what a fact reads of a work item comes from the profile of its tracker: its state, its blockers, its postponed label. */
    @Test
    fun readsTheProfileOfTheTracker() {
        val given = parseProfile(PROFILE)
        fun read(description: String = "", vararg labels: String, state: WorkItemState = WorkItemState.OPEN, profile: Profile = given) =
            insightItems(listOf(WorkItem(9, "Export", state, "https://tracker.example/9", description, labels.toList())), profile, "app", Regex("/app/-/issues/(\\d+)"), Regex("example.org/issues/(\\d+)")).single()
        assertEquals(ItemRef("app", 9), read().ref)
        val section = "## Blocked by\n\n- #8\n- https://requests.example.org/issues/7\n"
        assertEquals(listOf(ItemRef("app", 8)) to true, read(section).let { it.blockers to it.requests })
        // Where the links are not known, a section that somebody wrote says nothing, and the labels still count.
        val github = given.copy(deliveryTracker = given.deliveryTracker.copy(provider = "github", access = Access.READ))
        assertEquals(Triple(emptyList(), false, true), read(section, "state::review", profile = github).let { Triple(it.blockers, it.requests, it.lifted) })
        assertEquals(listOf(true, false, false), listOf("state::doing", "state::ready", "state::blocked").map { read("", it).inProgress })
        assertEquals(listOf(false, true, false), listOf("state::doing", "state::review", "state::blocked").map { read("", it).lifted })
        assertEquals(listOf(false, false, true), listOf("state::doing", "state::review", "state::blocked").map { read("", it).blocked })
        assertEquals(true, read(state = WorkItemState.CLOSED).lifted)
        assertEquals("Deferred", read("", "Deferred").postponed)
        assertEquals(null, read("", "later").postponed)
    }
}

/** An invented profile whose `deferred` means "postponed" (insights § Interfaces). */
internal val PROFILE = """
    {"name": "example", "deliveryTracker": {"provider": "gitlab", "apiUrl": "https://gitlab.example.org/api/v4", "project": "g/p"},
     "insights": {"postponed": ["deferred"]},
     "dependencies": {
       "headings": ["Blocked by"], "columns": ["Blocker", "Source", "Version", "Status", "Blocking"],
       "workItemSource": "Tracker", "requestSource": "Request", "liftedWords": ["lifted"], "blockingWord": "**blocking**",
       "openWord": "open", "developmentFinishedWord": "development finished", "closedWord": "closed", "help": "_Help._",
       "tableMarkers": {"start": "<!-- B:START -->", "end": "<!-- B:END -->"}, "syncMarker": "<!-- B:SYNC {ids} -->",
       "contextMarkers": {"start": "<!-- B:CONTEXT {id} -->", "end": "<!-- B:CONTEXT:END -->"},
       "steeringMarkers": {"start": "<!-- S:START -->", "end": "<!-- S:END -->"},
       "nearFinalStates": ["state::review"], "workflowStates": ["state::ready", "state::doing", "state::review", "state::blocked"],
       "blockedLabel": "state::blocked", "priorityScale": ["priority::1", "priority::2"], "releaseSuffix": " - m"},
     "workQueues": {"stateQueues": {"development": ["state::doing"], "nextToStart": ["state::ready"]}}}
""".trimIndent()
