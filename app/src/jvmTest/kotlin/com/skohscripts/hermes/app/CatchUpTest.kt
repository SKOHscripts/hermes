package com.skohscripts.hermes.app

import com.skohscripts.hermes.conformance.FakeGitLab
import com.skohscripts.hermes.conformance.InMemoryTracker
import com.skohscripts.hermes.core.Allowance
import com.skohscripts.hermes.core.FamilyItem
import com.skohscripts.hermes.core.DeliveryTracker
import com.skohscripts.hermes.core.HistoryEvent
import com.skohscripts.hermes.core.HumanComment
import com.skohscripts.hermes.core.ReadHistory
import com.skohscripts.hermes.core.RecentComments
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemFamily
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.learning.EventKind
import com.skohscripts.hermes.core.learning.RecordedComment
import com.skohscripts.hermes.core.learning.RecordedEvent
import com.skohscripts.hermes.core.profile.LearningSettings
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import com.skohscripts.hermes.providers.requestLink
import com.skohscripts.hermes.storage.LearningStore
import com.skohscripts.hermes.storage.LocalStore
import kotlinx.coroutines.test.runTest
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals

/** The history of the tracker in the learning base: the first reading, in the background, and the reading on request. */
class CatchUpTest {
    private val dir = createTempDirectory("catch-up-test")
    private val err = mutableListOf<String>()
    private val example = parseProfile(File("../profiles/example.json").readText())
    private val settings = example.deliveryTracker

    private fun clock(day: String) = Clock.fixed(Instant.parse("${day}T10:00:00Z"), ZoneOffset.UTC)

    private fun base() = LearningStore.open(dir.resolve(LEARNING_FILE))

    private val one = WorkItem(1, "One", WorkItemState.OPEN, "", labels = listOf("state::doing"), milestone = "0.2")
    private val two = WorkItem(2, "Two", WorkItemState.CLOSED, "", closedAt = "2026-01-10T09:00:00Z")
    private val three = WorkItem(3, "Three", WorkItemState.CLOSED, "", closedAt = "2026-02-20T09:00:00Z")

    /** A tracker that holds [one], [two] and [three], with the history of the first and of the last. */
    private fun history() = FakeGitLab(TEST_TOKEN).apply {
        addProject(settings.project, listOf(one, two, three))
        addHistory(
            settings.project, 1,
            labels = listOf(
                HistoryEvent(1, true, "2026-02-03T08:00:00Z", "state::ready"), HistoryEvent(2, false, "2026-02-10T08:00:00Z", "state::ready"),
                HistoryEvent(3, true, "2026-02-10T08:00:01Z", "state::doing"),
                // One second after the refresh of the tests: the next refresh shows it.
                HistoryEvent(4, true, "2026-03-18T10:00:01Z", "state::review"),
            ),
            milestones = listOf(HistoryEvent(5, true, "2026-02-01T08:00:00Z", "0.2")),
        )
        addHistory(settings.project, 3, labels = listOf(HistoryEvent(6, true, "2026-02-01T08:00:00Z", "state::ready"), HistoryEvent(7, false, "2026-02-20T08:59:00Z", "state::ready")))
    }

    private fun tracker(fake: FakeGitLab, token: String = TEST_TOKEN) = GitLabTracker(settings.apiUrl, settings.project, token, mockClient(fake), retries = 0)

    private fun read(number: Long, day: String, kind: EventKind, value: String = "") = RecordedEvent(number, day, kind, value, fromTracker = true)

    /**
     * machine-learning R57: after a refresh, the history of the work items that wait is read from the tracker in
     * the background, by reads only: the closed ones first, the last closed first, then the open ones, each event
     * with its real day; what came after the refresh is left to the next one.
     */
    @Test
    fun readsClosedItemsFirstAndOnce() = runTest {
        val fake = history()
        // One work item at most: the last closed.
        openRecord(example, dir, err::add, clock("2026-03-18"))!!.use { record ->
            record.refreshed(tracker(fake).workItems(), null)
            assertEquals(FirstReading(1), record.readWaiting(tracker(fake), limit = 1))
        }
        val closings = listOf(read(2, "2026-01-10", EventKind.CLOSED), read(3, "2026-02-20", EventKind.CLOSED))
        val ofThree = listOf(
            read(3, "2026-02-01", EventKind.LABEL_ADDED, "state::ready"), read(3, "2026-02-01", EventKind.STATE_ENTERED, "state::ready"),
            read(3, "2026-02-20", EventKind.LABEL_REMOVED, "state::ready"), read(3, "2026-02-20", EventKind.STATE_LEFT, "state::ready"),
        )
        base().use { base ->
            assertEquals(listOf(2L, 1L), base.waiting(settings.apiUrl, settings.project, 500))
            assertEquals(closings + ofThree, base.events(settings.apiUrl, settings.project))
        }

        // A refresh starts the reading of what still waits, and no page waits for it: not before the whole history was read (storage
        // R30), as that reading gives the same events.
        LocalStore.open(dir.resolve("hermes.db"), clock("2026-03-18")).use { store ->
            openRecord(example, dir, err::add, clock("2026-03-18"))!!.use { record ->
                refreshCache(tracker(fake), store, settings, example.tracking(), record)
                record.catchUp(tracker(fake), store).join()
                base().use { assertEquals(listOf(2L, 1L), it.waiting(settings.apiUrl, settings.project, 500)) }
                store.replaceHistory(settings.apiUrl, settings.project, emptyMap(), emptyList())
                refreshCache(tracker(fake), store, settings, example.tracking(), record)
                record.catchUp(tracker(fake), store).join()
                // Once: nothing waits, and nothing is read again.
                assertEquals(FirstReading(0), record.readWaiting(tracker(fake)))
            }
        }
        base().use { base ->
            assertEquals(0, base.counts().waiting)
            assertEquals(
                closings + ofThree + listOf(
                    read(1, "2026-02-01", EventKind.RELEASE_ENTERED, "0.2"),
                    read(1, "2026-02-03", EventKind.LABEL_ADDED, "state::ready"), read(1, "2026-02-03", EventKind.STATE_ENTERED, "state::ready"),
                    read(1, "2026-02-10", EventKind.LABEL_REMOVED, "state::ready"), read(1, "2026-02-10", EventKind.STATE_LEFT, "state::ready"),
                    read(1, "2026-02-10", EventKind.LABEL_ADDED, "state::doing"), read(1, "2026-02-10", EventKind.STATE_ENTERED, "state::doing"),
                ),
                base.events(settings.apiUrl, settings.project),
            )
        }
        assertEquals(0, fake.writeAttempts)
        assertEquals(emptyList(), err)
    }

    /** machine-learning R57: the reading leaves a fifth of the limit of the tracker to the other tools of the person, without a word; what still waits is read once more of it is left. */
    @Test
    fun leavesAFifthOfTheLimit() = runTest {
        val fake = history()
        // 100 requests an hour, two of them for each work item.
        val counted = object : DeliveryTracker by tracker(fake) {
            override var allowance = Allowance(100, 23, kotlin.time.Instant.parse("2026-03-18T10:30:00Z"))
            override suspend fun labelEvents(number: Long) = tracker(fake).labelEvents(number).also { allowance = allowance.copy(left = allowance.left - 2) }
        }
        openRecord(example, dir, err::add, clock("2026-03-18"))!!.use { record ->
            record.refreshed(tracker(fake).workItems(), null)
            assertEquals(listOf(FirstReading(2), FirstReading(0)), List(2) { record.readWaiting(counted) })
            // The hour is over: what was left of it says nothing any more.
            counted.allowance = counted.allowance.copy(until = kotlin.time.Instant.parse("2026-03-18T10:00:00Z"))
            assertEquals(FirstReading(1), record.readWaiting(counted))
        }
        base().use { assertEquals(0, it.counts().waiting) }
        assertEquals(emptyList(), err)
    }

    /**
     * machine-learning R57: a reading that the tracker refuses stops until the next refresh and says why on the
     * error output; a tracker without history is not asked; a work item that the tracker no longer has waits no
     * more and keeps its events.
     */
    @Test
    fun stopsWhenTheTrackerRefuses() = runTest {
        val fake = history()
        val gone = WorkItem(9, "Gone", WorkItemState.CLOSED, "", closedAt = "2026-03-01T09:00:00Z")
        openRecord(example, dir, err::add, clock("2026-03-18"))!!.use { record ->
            record.refreshed(tracker(fake).workItems() + gone, null)
            assertEquals(FirstReading(0, "the token was refused (HTTP 401)"), record.readWaiting(tracker(fake, "another-token")))
            assertEquals(listOf("learning base: the reading of the history stopped at work item #9: the token was refused (HTTP 401)"), err)
            err.clear()
            assertEquals(FirstReading(0), record.readWaiting(InMemoryTracker(listOf(one))))
            base().use { assertEquals(listOf(9L, 3L, 2L, 1L), it.waiting(settings.apiUrl, settings.project, 500)) }

            assertEquals(FirstReading(4), record.readWaiting(tracker(fake)))
        }
        base().use { base ->
            assertEquals(0, base.counts().waiting)
            assertEquals(listOf(read(9, "2026-03-01", EventKind.CLOSED)), base.events(settings.apiUrl, settings.project).filter { it.number == 9L })
        }
        assertEquals(0, fake.writeAttempts)
        assertEquals(emptyList(), err)
    }

    /**
     * machine-learning R6: the history read on request gives its events to the base as the first reading does: the
     * real days replace those that the refreshes dated, and a second reading adds nothing.
     */
    @Test
    fun theHistoryReadOnRequestReachesTheBase() = runTest {
        val fake = history()
        // The first refresh saw the work item ready, the second one doing: the change bears the day of the second.
        openRecord(example, dir, err::add, clock("2026-03-10"))!!.use { it.refreshed(listOf(one.copy(labels = listOf("state::ready"))), null) }
        openRecord(example, dir, err::add, clock("2026-03-18"))!!.use { it.refreshed(listOf(one), null) }
        base().use { base ->
            assertEquals(
                listOf(EventKind.STATE_LEFT, EventKind.STATE_ENTERED, EventKind.LABEL_REMOVED, EventKind.LABEL_ADDED),
                base.events(settings.apiUrl, settings.project).onEach { assertEquals("2026-03-18", it.day) }.map { it.kind },
            )
        }
        LocalStore.open(dir.resolve("hermes.db"), clock("2026-03-18")).use { store ->
            store.replaceProjectCache(settings.apiUrl, settings.project, listOf(one), emptyList())
            openRecord(example, dir, err::add, clock("2026-03-18"))!!.use { record ->
                repeat(2) {
                    backfillHistory(tracker(fake), store, settings, example.dependencies, example.requestLink, record)
                    store.forgetHistory(settings)
                }
            }
        }
        base().use { base ->
            assertEquals(
                listOf(
                    read(1, "2026-02-01", EventKind.RELEASE_ENTERED, "0.2"),
                    read(1, "2026-02-03", EventKind.LABEL_ADDED, "state::ready"), read(1, "2026-02-03", EventKind.STATE_ENTERED, "state::ready"),
                    read(1, "2026-02-10", EventKind.LABEL_REMOVED, "state::ready"), read(1, "2026-02-10", EventKind.STATE_LEFT, "state::ready"),
                    read(1, "2026-02-10", EventKind.LABEL_ADDED, "state::doing"), read(1, "2026-02-10", EventKind.STATE_ENTERED, "state::doing"),
                ),
                base.events(settings.apiUrl, settings.project),
            )
            assertEquals(0, base.counts().waiting)
        }
        assertEquals(emptyList(), err)
    }

    /**
     * machine-learning R6: a history that the tracker was asked for before the last refresh of the work item is
     * not recorded, as it may lack what that refresh saw: the events stay, and the work item waits for another
     * reading.
     */
    @Test
    fun aHistoryOlderThanTheRefreshWaits() = runTest {
        val added = listOf(HistoryEvent(1, true, "2026-02-03T08:00:00Z", "state::doing"))
        openRecord(example, dir, err::add, clock("2026-03-10"))!!.use { it.refreshed(listOf(one.copy(labels = emptyList())), null) }
        openRecord(example, dir, err::add, clock("2026-03-18"))!!.use { record ->
            record.refreshed(listOf(one), null)
            val dated = base().use { it.events(settings.apiUrl, settings.project) }
            assertEquals(listOf("2026-03-18"), dated.map { it.day }.distinct())
            // Asked one second before the refresh.
            record.histories(listOf(ItemEvents(1, emptyList(), added, record.now().minusSeconds(1))))
            base().use { base ->
                assertEquals(dated, base.events(settings.apiUrl, settings.project))
                assertEquals(listOf(1L), base.waiting(settings.apiUrl, settings.project, 500))
            }
            // Asked at the refresh, or after: recorded.
            record.histories(listOf(ItemEvents(1, emptyList(), added, record.now())))
            base().use { base ->
                assertEquals(
                    listOf(read(1, "2026-02-03", EventKind.LABEL_ADDED, "state::doing"), read(1, "2026-02-03", EventKind.STATE_ENTERED, "state::doing")),
                    base.events(settings.apiUrl, settings.project),
                )
                assertEquals(emptyList(), base.waiting(settings.apiUrl, settings.project, 500))
            }
        }
        assertEquals(emptyList(), err)
    }

    /**
     * machine-learning R39, R57: the comments older than the last notes of a work item are read with its history,
     * by the read that gives a work item with its comments: they join those a refresh read, which stay, and what
     * they name is kept with them. The reading of the whole history (storage R25, R35) reads them too, and goes on when they
     * are refused. A profile that keeps no comment reads none, and the history is read all the same.
     */
    @Test
    fun readsTheOlderCommentsWithTheHistory() = runTest {
        fun said(day: String, text: String) = HumanComment("Ana Example", text, "${day}T08:00:00Z")
        val fake = history().apply {
            setFamily(settings.project, WorkItemFamily(FamilyItem(3, "Three", comments = listOf(said("2026-01-15", "Blocked by #1."), said("2026-02-19", "Done, as planned.")))))
        }
        // The refresh read the last notes of the work item, which start after the first comment.
        val recent = mapOf(3L to RecentComments(listOf(said("2026-02-19", "Done, as planned."), said("2026-03-01", "Reopen?")), since = "2026-02-01T00:00:00Z"))
        LocalStore.open(dir.resolve("hermes.db"), clock("2026-03-18")).use { store ->
            store.replaceProjectCache(settings.apiUrl, settings.project, tracker(fake).workItems(), emptyList())
            suspend fun whole(record: Record, tracker: DeliveryTracker = tracker(fake)) = backfillHistory(tracker, store, settings, example.dependencies, example.requestLink, record).items
            for (read in listOf<suspend (Record) -> Int>({ it.readWaiting(tracker(fake)).read }, { whole(it) })) {
                openRecord(example, dir, err::add, clock("2026-03-18"))!!.use { record ->
                    record.refreshed(tracker(fake).workItems(), null, CommentsRead.Read(recent))
                    assertEquals(3, read(record))
                }
                base().use { base ->
                    assertEquals(
                        mapOf(3L to listOf(RecordedComment("2026-01-15T08:00:00Z", "Blocked by #1."), RecordedComment("2026-02-19T08:00:00Z", "Done, as planned."), RecordedComment("2026-03-01T08:00:00Z", "Reopen?"))),
                        base.comments(settings.apiUrl, settings.project),
                    )
                    assertEquals(listOf(Triple(3L, "2026-01-15", 1L)), base.mentions(settings.apiUrl, settings.project).map { Triple(it.number, it.day, it.mention.number) })
                    assertEquals(0, base.counts().waiting)
                    base.forget()
                }
            }

            // Comments that come with the events of many work items (R57, storage R35) are not asked for again.
            store.forgetHistory(settings)
            openRecord(example, dir, err::add, clock("2026-03-18"))!!.use { record ->
                record.refreshed(tracker(fake).workItems(), null, CommentsRead.Read(recent))
                val given = tracker(fake)
                assertEquals(3, whole(record, object : DeliveryTracker by given {
                    override suspend fun histories(numbers: List<Long>, comments: Boolean) =
                        numbers.associateWith { ReadHistory(given.milestoneEvents(it), given.labelEvents(it), given.family(it).parent.comments.takeIf { comments }) }

                    override suspend fun family(number: Long) = throw TrackerException(TrackerError.HttpStatus(500))
                }))
                base().use {
                    assertEquals(3, it.comments(settings.apiUrl, settings.project).getValue(3L).size)
                    assertEquals(0, it.counts().waiting)
                    it.forget()
                }
            }

            // The comments refused: the history of the cache is read, and the work items still wait in the base.
            store.forgetHistory(settings)
            openRecord(example, dir, err::add, clock("2026-03-18"))!!.use { record ->
                record.refreshed(tracker(fake).workItems(), null)
                assertEquals(3, whole(record, object : DeliveryTracker by tracker(fake) {
                    override suspend fun family(number: Long) = throw TrackerException(TrackerError.HttpStatus(500))
                }))
            }
            base().use { base ->
                assertEquals(3, base.counts().waiting)
                base.forget()
            }
        }

        // Without comments: the history is read, and no comment enters the base.
        val without = example.copy(learning = LearningSettings(comments = false))
        openRecord(without, dir, err::add, clock("2026-03-18"))!!.use { record ->
            record.refreshed(tracker(fake).workItems(), null)
            assertEquals(FirstReading(3), record.readWaiting(tracker(fake)))
        }
        base().use { base ->
            assertEquals(emptyMap(), base.comments(settings.apiUrl, settings.project))
            assertEquals(0, base.counts().waiting)
        }
        assertEquals(0, fake.writeAttempts)
        assertEquals(emptyList(), err)
    }

    /** A tracker that holds [history], with a comment of the last closed work item, and that notes what it is asked for: [events] and [comments], by work item; [then] runs once it gave either. */
    private inner class Asked(val then: suspend (Asked) -> Unit = {}) {
        val events = mutableListOf<Long>()
        val comments = mutableListOf<Long>()
        val fake = history().apply { setFamily(settings.project, WorkItemFamily(FamilyItem(3, "Three", comments = listOf(HumanComment("Ana Example", "Blocked by #1.", "2026-01-15T08:00:00Z"))))) }
        val tracker = object : DeliveryTracker by tracker(fake) {
            override suspend fun labelEvents(number: Long) = tracker(fake).labelEvents(number).also { events += number; then(this@Asked) }
            override suspend fun family(number: Long) = tracker(fake).family(number).also { comments += number; then(this@Asked) }
        }
    }

    private class Moving(private var time: Instant = Instant.parse("2026-03-18T10:00:00Z")) : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId) = this
        override fun instant() = time
        fun minute() { time = time.plusSeconds(60) }
    }

    /** The work items whose labels the base dates from the tracker. */
    private fun dated() = base().use { base -> base.events(settings.apiUrl, settings.project).filter { it.kind == EventKind.LABEL_ADDED && it.fromTracker }.map { it.number }.toSet() }

    /** machine-learning R57: a reading of the history that starts before the refresh is recorded in the base loses nothing of what it read: the base has it all when the reading ends, comments included, and the tracker is asked once. */
    @Test
    fun recordsWhatCameBeforeItsWorkItem() = runTest {
        val moving = Moving()
        LocalStore.open(dir.resolve("hermes.db"), moving).use { store ->
            openRecord(example, dir, err::add, moving)!!.use { record ->
                // The refresh is recorded a minute later, while the third one is read.
                val asked = Asked { if (it.events.size == 3 && it.comments.size == 2) { moving.minute(); record.refreshed(tracker(it.fake).workItems(), null) } }
                store.replaceProjectCache(settings.apiUrl, settings.project, tracker(asked.fake).workItems(), emptyList())
                assertEquals(3, backfillHistory(asked.tracker, store, settings, example.dependencies, example.requestLink, record).items)
                assertEquals(listOf(3L, 2L, 1L) to listOf(3L, 2L, 1L), asked.events to asked.comments)
            }
        }
        assertEquals(setOf(1L, 3L), dated())
        base().use { base ->
            assertEquals(0, base.counts().waiting)
            assertEquals(listOf("Blocked by #1."), base.comments(settings.apiUrl, settings.project)[3L]?.map { it.body })
        }
        assertEquals(emptyList(), err)
    }

    /**
     * machine-learning R57: a base that missed what was read, as the run was cut before the refresh was recorded, takes it in the first reading from the events that
     * HERMES keeps: the tracker is asked for the older comments alone, and for the events of a work item that changed since. A refresh recorded meanwhile has nothing asked twice.
     */
    @Test
    fun takesWhatTheBaseMissed() = runTest {
        val moving = Moving()
        var refresh: (suspend () -> Unit)? = null
        val asked = Asked { refresh?.let { refresh = null; it() } }
        val items = tracker(asked.fake).workItems()
        LocalStore.open(dir.resolve("hermes.db"), moving).use { store ->
            suspend fun run(does: suspend (Record) -> Unit) = openRecord(example, dir, err::add, moving)!!.use { does(it) }
            store.replaceProjectCache(settings.apiUrl, settings.project, items, emptyList())
            run { backfillHistory(asked.tracker, store, settings, example.dependencies, example.requestLink, it) }
            assertEquals(listOf("learning base: the history read of 3 work item(s) is kept until a refresh has recorded them"), err)
            store.replaceProjectCache(settings.apiUrl, settings.project, items.map { if (it.number == 1L) it.copy(labels = it.labels + "late") else it }, emptyList())
            asked.comments.clear()
            run { record ->
                record.keepsHistory(asked.tracker) { numbers, at -> store.keptHistory(settings, example.dependencies, numbers, at) }
                record.refreshed(items, null)
                refresh = { moving.minute(); record.refreshed(items, null) }
                assertEquals(FirstReading(3), record.readWaiting(asked.tracker))
            }
        }
        assertEquals(listOf(3L, 2L, 1L, 1L) to listOf(3L, 2L, 1L), asked.events to asked.comments)
        assertEquals(setOf(1L, 3L), dated())
        base().use { base -> assertEquals(0 to setOf(3L), base.counts().waiting.toInt() to base.comments(settings.apiUrl, settings.project).keys) }
    }

    /** machine-learning R8: what is forgotten while a reading of the history runs stays so: the work items read after that bring no comment back. */
    @Test
    fun bringsNothingBackOnceForgotten() = runTest {
        val fake = history().apply {
            for (item in listOf(one, two, three)) setFamily(settings.project, WorkItemFamily(FamilyItem(item.number, item.title, comments = listOf(HumanComment("Ana Example", "Said there.", "2026-01-15T08:00:00Z")))))
        }
        LocalStore.open(dir.resolve("hermes.db"), clock("2026-03-18")).use { store ->
            openRecord(example, dir, err::add, clock("2026-03-18"))!!.use { record ->
                store.replaceProjectCache(settings.apiUrl, settings.project, tracker(fake).workItems(), emptyList())
                record.refreshed(tracker(fake).workItems(), null)
                val forgetting = object : DeliveryTracker by tracker(fake) {
                    override suspend fun labelEvents(number: Long): List<HistoryEvent> {
                        if (number == 2L) {
                            assertEquals(setOf(3L), base().use { it.comments(settings.apiUrl, settings.project).keys })
                            record.forget()
                        }
                        return tracker(fake).labelEvents(number)
                    }
                }
                assertEquals(3, backfillHistory(forgetting, store, settings, example.dependencies, example.requestLink, record).items)
            }
        }
        base().use { assertEquals(emptyMap(), it.comments(settings.apiUrl, settings.project)) }
    }
}
