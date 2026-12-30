package com.skohscripts.hermes.storage

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.skohscripts.hermes.core.Milestone
import com.skohscripts.hermes.core.backlog.DURATION_KEPT_DAYS
import com.skohscripts.hermes.core.backlog.EntryDays
import com.skohscripts.hermes.core.backlog.EntryTracking
import com.skohscripts.hermes.core.backlog.NO_TRACKING
import com.skohscripts.hermes.core.backlog.StateDuration
import com.skohscripts.hermes.core.backlog.Stay
import com.skohscripts.hermes.core.backlog.TrackedItem
import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.forecast.BurnPoint
import com.skohscripts.hermes.core.history.HistoryEntry
import com.skohscripts.hermes.core.history.Outcome
import com.skohscripts.hermes.core.insights.Answered
import com.skohscripts.hermes.core.insights.InsightAnswer
import com.skohscripts.hermes.core.insights.InsightKind
import com.skohscripts.hermes.core.insights.InsightOutcome
import com.skohscripts.hermes.core.product.Account
import com.skohscripts.hermes.core.product.AnsweredAccounts
import com.skohscripts.hermes.core.product.AnsweredPair
import com.skohscripts.hermes.core.product.ItemAddress
import com.skohscripts.hermes.core.product.ItemLink
import com.skohscripts.hermes.core.product.LinkKind
import com.skohscripts.hermes.core.product.PartKind
import com.skohscripts.hermes.core.product.ProductRelease
import com.skohscripts.hermes.core.product.ReleasePart
import com.skohscripts.hermes.core.product.Said
import com.skohscripts.hermes.core.queues.TakenItem
import com.skohscripts.hermes.core.releasenotes.ReleaseNote
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.storage.db.HermesDatabase
import java.nio.file.Path
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/** A description as it was before a rewrite (docs/spec/storage.md R7). */
data class DescriptionBackup(val text: String, val savedAt: Instant)

/** Labels and assignees are one column each, a JSON array of texts (storage.md § Decisions). */
private val TEXTS = ListSerializer(String.serializer())

/** Why a file was not opened (storage R3, R4). */
open class StoreOpenException(message: String) : Exception(message)

/** A file that a newer HERMES wrote: sound, and not to be touched by this one (machine-learning R43). */
class NewerStoreException(message: String) : StoreOpenException(message)

/**
 * The local store, one SQLite file (docs/spec/storage.md). Its functions are blocking: a caller in a coroutine runs
 * them on `Dispatchers.IO`. A tracker is its API address, a project its path on that tracker (storage § Business rules).
 */
class LocalStore private constructor(
    private val driver: JdbcSqliteDriver,
    private val database: HermesDatabase,
    private val clock: Clock,
) : AutoCloseable {
    /** The readings begun and the work items saved so far, in one count: a clock may give two of them the same time (storage R16, R18). */
    private val order = AtomicLong()

    /** How often what the insights read has changed, counted once each change is written: who reads them in between reads them again (insights R6). */
    private val changed = AtomicLong()

    /** The rank of the last save of each work item on its own, and that of the reading that each project was last replaced with. */
    private val saved = ConcurrentHashMap<Triple<String, String, Long>, Long>()
    private val kept = ConcurrentHashMap<Pair<String, String>, Long>()

    /** Runs the writes of [block] as one: all of them are kept, or none when one fails (storage R27). */
    fun <T> transaction(block: () -> T): T = database.transactionWithResult {
        // A write first, though of no row: SQLite makes it wait for the end of another write, while it refuses at once a transaction that
        // writes after it has read when another one wrote in between (storage R31).
        database.cacheQueries.deleteWorkItems("", "")
        block()
    }

    /**
     * Saves [previous] before a rewrite and keeps the item's [BACKUPS_KEPT] newest backups, by order of saving
     * (storage R5, R6, R8); [savedAt] is given for a backup that another application saved (storage R27).
     */
    fun saveDescriptionBackup(tracker: String, project: String, item: String, previous: String, savedAt: Instant = clock.instant()) {
        val q = database.descriptionBackupQueries
        database.transaction {
            q.insert(tracker, project, item, previous, savedAt.toEpochMilli())
            q.deleteBeyond(tracker, project, item, BACKUPS_KEPT.toLong())
        }
    }

    /** The backups of an item, newest first (storage R7). */
    fun descriptionBackups(tracker: String, project: String, item: String): List<DescriptionBackup> =
        database.descriptionBackupQueries.ofItem(tracker, project, item) { text, savedAt ->
            DescriptionBackup(text, Instant.ofEpochMilli(savedAt))
        }.executeAsList()

    /** Whether HERMES wrote a description of this project (storage R5): it saves the one before each time. */
    fun hasDescriptionBackups(tracker: String, project: String): Boolean = database.descriptionBackupQueries.anyOf(tracker, project).executeAsOne()

    /**
     * Replaces the cache of a project with what a refresh read, in one transaction, records the time of the refresh
     * and the snapshot of the day, and returns the number of cached items that are no longer listed (storage R9 to
     * R12, R23). A number or identifier listed twice fails the table's key, which rolls the whole replacement back.
     * What was saved on its own after the reading of rank [since] began stays, unless the tracker gives a later change
     * (R18); once a reading that began later is kept, this one changes nothing and gives `null` (R16).
     */
    fun replaceProjectCache(tracker: String, project: String, items: List<WorkItem>, milestones: List<Milestone>, track: EntryTracking = NO_TRACKING, since: Long = reading()): Int? {
        val q = database.cacheQueries
        return transaction {
            if ((kept[tracker to project] ?: 0) > since) return@transaction null
            val before = workItems(tracker, project).associateBy { it.number }
            val read = items.associateBy { it.number }
            val meanwhile = before.values.filter { (saved[Triple(tracker, project, it.number)] ?: 0) > since && !changedAfter(read[it.number], it) }
            val current = items.filter { one -> meanwhile.none { it.number == one.number } } + meanwhile
            q.deleteWorkItems(tracker, project)
            val tracked = current.map { track(before[it.number], it, today().toString()) }
            record(tracker, project, tracked)
            q.deleteMilestones(tracker, project)
            for (m in milestones) {
                q.insertMilestone(tracker, project, m.id, m.title, if (m.open) 1 else 0, m.startDate, m.dueDate, m.description, m.webUrl)
            }
            if (refreshedAt(tracker, project) == null) saveSetting(tracker, project, FIRST_READ_ON, today().toString())
            q.setRefreshedAt(tracker, project, clock.instant().toEpochMilli())
            val day = today().toString()
            database.snapshotQueries.deleteDay(tracker, project, day)
            for ((release, own) in tracked.map { it.item }.filter { !it.milestone.isNullOrEmpty() && !it.notDelivered }.groupBy { it.milestone!! }) {
                val open = own.count { it.state == WorkItemState.OPEN }
                database.snapshotQueries.insert(tracker, project, day, release, open.toLong(), (own.size - open).toLong())
            }
            kept[tracker to project] = since
            (before.keys - current.map { it.number }.toSet()).size
        }?.also { changed.incrementAndGet() }
    }

    /** Whether the tracker gave [read] a later time of change than [own], which HERMES saved: the texts may write it in two zones. */
    private fun changedAfter(read: WorkItem?, own: WorkItem): Boolean {
        val (theirs, ours) = listOf(read, own).map { item -> item?.updatedAt?.let { runCatching { Instant.parse(it) }.getOrNull() } }
        return theirs != null && ours != null && theirs > ours
    }

    /** The rank of a reading of a tracker, to take before it begins, for [replaceProjectCache] (storage R16, R18). */
    fun reading(): Long = order.incrementAndGet()

    /** Replaces the cached work item of [item]'s number, or adds it; the rest of the cache stays (storage R18). */
    fun saveWorkItem(tracker: String, project: String, item: WorkItem, track: EntryTracking = NO_TRACKING) {
        // Before the write: a refresh that ends meanwhile leaves the row, which this then replaces.
        saved[Triple(tracker, project, item.number)] = reading()
        transaction {
            val before = workItems(tracker, project).firstOrNull { it.number == item.number }
            database.cacheQueries.deleteWorkItem(tracker, project, item.number)
            record(tracker, project, listOf(track(before, item, today().toString())))
        }
        changed.incrementAndGet()
    }

    /** The durations of the workflow states that the items of a project left, oldest record first (storage R20). */
    fun stateDurations(tracker: String, project: String): List<StateDuration> =
        database.cacheQueries.stateDurations(tracker, project) { state, days -> StateDuration(state, days.toInt()) }.executeAsList()

    /**
     * Replaces what the refreshes recorded with what the history of the tracker says, in one transaction (storage
     * R25): the entry [days] of each work item named, the durations of the project by the [stays] left within the
     * days kept, oldest first, the time of the reading, and that of the refresh whose data it looked at. Without [stays], those that the
     * refreshes recorded are left (R38).
     */
    fun replaceHistory(tracker: String, project: String, days: Map<Long, EntryDays>, stays: List<Stay>?) = database.transaction {
        setEntryDays(tracker, project, days)
        if (stays != null) {
            database.cacheQueries.deleteStateDurations(tracker, project)
            addStateDurations(tracker, project, stays)
        }
        saveSetting(tracker, project, HISTORY_READ_AT, clock.instant().toString())
        refreshedAt(tracker, project)?.let { saveSetting(tracker, project, HISTORY_DATA_AT, "$it") }
    }

    /** Gives the cached work items named by [days] these entry days (storage R25, R27). */
    fun setEntryDays(tracker: String, project: String, days: Map<Long, EntryDays>) = database.transaction {
        for ((number, entry) in days) database.cacheQueries.setEntryDays(entry.release, entry.state, entry.blocked, tracker, project, number)
    }

    /** Adds [stays] to the state durations, each recorded on the day it was left, those older than the days kept left out (storage R25, R27). */
    fun addStateDurations(tracker: String, project: String, stays: List<Stay>) = database.transaction {
        val oldest = today().minusDays(DURATION_KEPT_DAYS.toLong()).toString()
        for (stay in stays.filter { it.leftOn >= oldest }.sortedBy { it.leftOn }) database.cacheQueries.insertStateDuration(tracker, project, stay.state, stay.days.toLong(), stay.leftOn)
    }

    /** Records what [release] counted on [day], `YYYY-MM-DD`; fails when the store has a snapshot of that release and day (storage R27). */
    fun addSnapshot(tracker: String, project: String, day: String, release: String, open: Int, closed: Int) =
        database.snapshotQueries.insert(tracker, project, day, release, open.toLong(), closed.toLong())

    /**
     * The day of the first refresh of a project, up to which its entry days may be bounds (storage R19), or that of its oldest snapshot
     * when it is earlier; `null` when it has neither.
     */
    fun firstReadOn(tracker: String, project: String): kotlinx.datetime.LocalDate? =
        listOfNotNull(setting(tracker, project, FIRST_READ_ON), database.snapshotQueries.firstDay(tracker, project).executeAsOne().day).minOrNull()?.let(kotlinx.datetime.LocalDate::parse)

    /** When the history of the tracker was last read for a project, `null` when it never was (storage R25). */
    fun historyReadAt(tracker: String, project: String): Instant? = setting(tracker, project, HISTORY_READ_AT)?.let(Instant::parse)

    /** The refresh whose data that reading looked at (storage R30); the reading itself for one of a version that did not keep it. */
    fun historyDataAt(tracker: String, project: String): Instant? = setting(tracker, project, HISTORY_DATA_AT)?.let(Instant::parse) ?: historyReadAt(tracker, project)

    /** What the refreshes saw of [release], one point for each day that had one, oldest first (storage R23). */
    fun releaseSnapshots(tracker: String, project: String, release: String): List<BurnPoint> =
        database.snapshotQueries.ofRelease(tracker, project, release) { day, open, closed -> BurnPoint(kotlinx.datetime.LocalDate.parse(day), open.toInt(), closed.toInt()) }.executeAsList()

    /** The day of the machine, on which an entry is recorded (storage R19). */
    private fun today(): LocalDate = LocalDate.now(clock.withZone(ZoneId.systemDefault()))

    /** Inserts the [tracked] items with their entry days, records the durations of the states they left and deletes the old ones (storage R19, R20). */
    private fun record(tracker: String, project: String, tracked: List<TrackedItem>) {
        val q = database.cacheQueries
        for ((item, left) in tracked) {
            q.insertWorkItem(
                tracker, project, item.number, item.title, item.state.name, item.webUrl, item.description,
                Json.encodeToString(TEXTS, item.labels), item.milestone, item.milestoneDueDate,
                Json.encodeToString(TEXTS, item.assignees), item.author, item.createdAt, item.updatedAt, item.closedAt,
                item.dueDate, item.weight?.toLong(), item.commentCount.toLong(), item.projectId, item.releaseSince, item.stateSince, item.blockedSince,
                if (item.notDelivered) 1 else 0,
            )
            if (left != null) q.insertStateDuration(tracker, project, left.state, left.days.toLong(), today().toString())
        }
        if (tracked.any { it.left != null }) q.deleteStateDurationsBefore(tracker, project, today().minusDays(DURATION_KEPT_DAYS.toLong()).toString())
    }

    /** The cached work items of a project, by number, with every field a refresh handed (storage R9, R13). */
    fun workItems(tracker: String, project: String): List<WorkItem> = database.cacheQueries.workItems(tracker, project, ::cached).executeAsList()

    /** Those of these [numbers] (storage R38); SQLite takes 32,766 values in one question. */
    fun workItems(tracker: String, project: String, numbers: Set<Long>): List<WorkItem> =
        numbers.sorted().chunked(30_000).flatMap { database.cacheQueries.workItemsNumbered(tracker, project, it, ::cached).executeAsList() }

    /** Those that are open (storage R38). */
    fun openWorkItems(tracker: String, project: String): List<WorkItem> = database.cacheQueries.workItemsOpen(tracker, project, ::cached).executeAsList()

    private fun cached(
        number: Long, title: String, state: String, webUrl: String, description: String, labels: String, milestone: String?, milestoneDueDate: String?, assignees: String, author: String?,
        createdAt: String?, updatedAt: String?, closedAt: String?, dueDate: String?, weight: Long?, commentCount: Long, projectId: Long?, releaseSince: String?, stateSince: String?, blockedSince: String?,
        notDelivered: Long,
    ) = WorkItem(
        number, title, WorkItemState.valueOf(state), webUrl, description, Json.decodeFromString(TEXTS, labels), milestone,
        milestoneDueDate, Json.decodeFromString(TEXTS, assignees), author, createdAt, updatedAt, closedAt, dueDate,
        weight?.toInt(), commentCount.toInt(), projectId, releaseSince, stateSince, blockedSince, notDelivered != 0L,
    )

    /** The web address of a cached work item of the project, `null` when none has one: it says where the project stands (storage R34). */
    fun workItemAddress(tracker: String, project: String): String? = database.cacheQueries.workItemAddress(tracker, project).executeAsOneOrNull()

    /** What the last reading of the links of a project gave, by number (storage R34). */
    fun itemLinks(tracker: String, project: String): List<ItemLink> = database.linkQueries.itemLinks(tracker, project) { number, kind, other, title, state ->
        ItemLink(number, LinkKind.valueOf(kind), other, title, state?.let(WorkItemState::valueOf))
    }.executeAsList()

    /** Keeps [links] in place of those of the project (storage R34). */
    fun replaceItemLinks(tracker: String, project: String, links: List<ItemLink>) {
        database.transaction {
            database.linkQueries.deleteItemLinks(tracker, project)
            for (link in links) insertItemLink(tracker, project, link)
        }
        changed.incrementAndGet()
    }

    /** Adds [link], which HERMES has just written in the tracker, to those of the project (storage R34); the next refresh reads them all again. */
    fun saveItemLink(tracker: String, project: String, link: ItemLink) {
        insertItemLink(tracker, project, link)
        changed.incrementAndGet()
    }

    private fun insertItemLink(tracker: String, project: String, link: ItemLink) {
        database.linkQueries.insertItemLink(tracker, project, link.number, link.kind.name, link.other, link.title, link.state?.name)
    }

    /** The cached milestones of a project, by identifier (storage R9, R13). */
    fun milestones(tracker: String, project: String): List<Milestone> =
        database.cacheQueries.milestones(tracker, project) { id, title, open, startDate, dueDate, description, webUrl ->
            Milestone(id, title, open != 0L, startDate, dueDate, description, webUrl)
        }.executeAsList()

    /** The project that the pages of a whole reading are kept under, which none has: the pages of HERMES see nothing of them. */
    private fun aside(project: String) = "$project (reading)"

    /** Keeps the [items] of a page of a whole reading, with the numbers of their [parents] and their other native [links], beside the cache of the project, which stays as it is (storage R38). */
    fun savePage(tracker: String, project: String, items: List<WorkItem>, parents: Map<Long, Long>, links: List<ItemLink> = emptyList()) = database.transaction {
        val aside = aside(project)
        for (item in items) {
            database.cacheQueries.deleteWorkItem(tracker, aside, item.number)
            database.linkQueries.deleteItemLinksOf(tracker, aside, item.number)
        }
        record(tracker, aside, items.map { TrackedItem(it) })
        for ((number, parent) in parents) insertItemLink(tracker, aside, ItemLink(number, LinkKind.PARENT, "$parent"))
        for (link in links) insertItemLink(tracker, aside, link)
    }

    /** What [savePage] kept of the project: the work items, by number, their parents, and their other links. */
    fun pagesRead(tracker: String, project: String): Triple<List<WorkItem>, Map<Long, Long>, List<ItemLink>> {
        val (parents, links) = itemLinks(tracker, aside(project)).partition { it.kind == LinkKind.PARENT }
        return Triple(workItems(tracker, aside(project)), parents.associate { it.number to it.other.toLong() }, links)
    }

    /** Forgets what [savePage] kept of the project. */
    fun forgetPages(tracker: String, project: String) = database.transaction {
        database.cacheQueries.deleteWorkItems(tracker, aside(project))
        database.linkQueries.deleteItemLinks(tracker, aside(project))
    }

    /** The time of the last refresh of a project, or `null` when it was never refreshed (storage R12). */
    fun refreshedAt(tracker: String, project: String): Instant? =
        database.cacheQueries.refreshedAt(tracker, project).executeAsOneOrNull()?.let(Instant::ofEpochMilli)

    /** The text kept under [key] for a project, or `null` (storage R17). */
    fun setting(tracker: String, project: String, key: String): String? =
        database.settingQueries.valueOf(tracker, project, key).executeAsOneOrNull()

    /** Keeps [value] under [key] for a project, in place of the text kept before (storage R17). */
    fun saveSetting(tracker: String, project: String, key: String, value: String) {
        database.settingQueries.save(tracker, project, key, value)
    }

    /** [saveSetting] of what a refresh read beside the work items: another text than the one kept is a change of the cache (insights R6). */
    fun saveRead(tracker: String, project: String, key: String, value: String) {
        if (setting(tracker, project, key) == value) return
        saveSetting(tracker, project, key, value)
        changed.incrementAndGet()
    }

    /**
     * Keeps [note] as a new draft of a project and returns its number, from 1 and never given twice (storage R21);
     * the two times, in milliseconds, are given for a draft that another application kept (storage R27).
     */
    fun createReleaseNote(tracker: String, project: String, note: ReleaseNote, createdAt: Long = clock.millis(), updatedAt: Long = createdAt): Long = database.transactionWithResult {
        database.releaseNoteQueries.insert(tracker, project, Json.encodeToString(ReleaseNote.serializer(), note), createdAt, updatedAt)
        database.releaseNoteQueries.lastId().executeAsOne()
    }

    /** The drafts of a project, most recently saved first (storage R21). */
    fun releaseNotes(tracker: String, project: String): List<ReleaseNote> =
        database.releaseNoteQueries.ofProject(tracker, project, ::releaseNote).executeAsList()

    /** The draft [id] of a project, or `null` (storage R21). */
    fun releaseNote(tracker: String, project: String, id: Long): ReleaseNote? =
        database.releaseNoteQueries.byId(tracker, project, id, ::releaseNote).executeAsOneOrNull()

    /** Replaces the draft that has the number of [note] and dates the save; false when the project has none (storage R21). */
    fun saveReleaseNote(tracker: String, project: String, note: ReleaseNote): Boolean = database.transactionWithResult {
        database.releaseNoteQueries.save(Json.encodeToString(ReleaseNote.serializer(), note), clock.millis(), tracker, project, note.id)
        database.releaseNoteQueries.changed().executeAsOne() > 0
    }

    /** Deletes the draft [id] of a project; false when the project has none (storage R21). */
    fun deleteReleaseNote(tracker: String, project: String, id: Long): Boolean = database.transactionWithResult {
        database.releaseNoteQueries.delete(tracker, project, id)
        database.releaseNoteQueries.changed().executeAsOne() > 0
    }

    /** Stores the entries of a run of the project, in their order (storage R22). */
    fun addHistory(tracker: String, project: String, entries: List<HistoryEntry>) = database.transaction {
        for (entry in entries) {
            database.historyQueries.insert(tracker, project, entry.run, entry.at, entry.source, entry.outcome.name, entry.item, entry.request, entry.text)
        }
    }

    /** The newest entries of the project, the last stored first, [limit] at most (storage R22). */
    fun history(tracker: String, project: String, limit: Long): List<HistoryEntry> =
        database.historyQueries.newest(tracker, project, limit) { run, at, source, outcome, item, request, text ->
            HistoryEntry(run, at, source, Outcome.valueOf(outcome), text, item, request)
        }.executeAsList()

    /** How many entries the project has (storage R22). */
    fun historySize(tracker: String, project: String): Long = database.historyQueries.countOfProject(tracker, project).executeAsOne()

    /** How often the cached work items, what a refresh read beside them, their links, what a person said of two of them, which ones were taken in "To do" or a product release have changed since the store was opened (insights R6, product R23, R68, work-queues R43): it moves once a change is written. */
    val changes: Long get() = changed.get()

    /** The day, `YYYY-MM-DD`, on which HERMES first saw each insight [inForce] on [today], by kind and subject (insights R6): those that left are forgotten, but for the kinds [unknown] for now. */
    fun seeInsights(inForce: Set<Pair<InsightKind, String>>, today: String, unknown: Set<InsightKind> = emptySet()): Map<Pair<InsightKind, String>, String> = transaction {
        val q = database.insightQueries
        val before = q.seen().executeAsList().mapNotNull { row -> kindOf(row.kind)?.let { (it to row.subject) to row.first_day } }.toMap()
        val now = before.filterKeys { it.first in unknown } + inForce.associateWith { before[it] ?: today }
        if (now != before) {
            q.forgetSeen()
            for ((one, firstDay) in now) q.see(one.first.name, one.second, firstDay)
        }
        now
    }

    /** What a person said of the labels of a project (product R65): the subject that each one is in, empty for none. */
    fun subjectLabels(tracker: String, project: String): Map<String, String> =
        database.subjectQueries.said(tracker, project).executeAsList().associate { it.label to it.subject }

    /** Keeps what is [said] of labels of a project, all of it or none: the subject of each one, or `null` to forget what was said of it (product R65). */
    fun saveSubjectLabels(tracker: String, project: String, said: Map<String, String?>) = transaction {
        for ((label, subject) in said) {
            if (subject == null) database.subjectQueries.forget(tracker, project, label) else database.subjectQueries.say(tracker, project, label, subject)
        }
    }

    /** The releases of the products, those set aside too, in the order they were made (product R29, R68). */
    fun productReleases(): List<ProductRelease> {
        val q = database.productReleaseQueries
        return q.releases().executeAsList().map { one ->
            val parts = q.parts(one.id) { tracker, project, kind, number, title -> ReleasePart(tracker, project, PartKind.valueOf(kind), number, title) }.executeAsList()
            ProductRelease(one.id, one.name, parts, one.due_date, one.aside == 1L)
        }
    }

    /** Keeps a product [release], a new one when its id is 0, and returns its id; what was recorded of it stays (product R68). */
    fun saveProductRelease(release: ProductRelease): Long = transaction {
        val q = database.productReleaseQueries
        val aside = if (release.aside) 1L else 0L
        val id = if (release.id == 0L) {
            q.add(release.name, release.dueDate, aside)
            q.added().executeAsOne()
        } else {
            q.change(release.name, release.dueDate, aside, release.id)
            release.id
        }
        q.forgetParts(id)
        for (part in release.parts) q.addPart(id, part.tracker, part.project, part.kind.name, part.number, part.title)
        id
    }.also { changed.incrementAndGet() }

    /** What the product release [id] counted, one point for each day recorded, oldest first (product R69). */
    fun releaseDays(id: Long): List<BurnPoint> =
        database.productReleaseQueries.days(id) { day, open, closed -> BurnPoint(kotlinx.datetime.LocalDate.parse(day), open.toInt(), closed.toInt()) }.executeAsList()

    /** The day that each work item of a project was first seen in the product release [id], by number (product R69). */
    fun releaseEntries(id: Long, tracker: String, project: String): Map<Long, kotlinx.datetime.LocalDate> =
        database.productReleaseQueries.items(id, tracker, project) { number, day -> number to kotlinx.datetime.LocalDate.parse(day) }.executeAsList().toMap()

    /** Records what the product release [id] counts on a day, [point], in place of what that day had, and its work items by tracker and project (product R69). */
    fun recordRelease(id: Long, point: BurnPoint, items: Map<Pair<String, String>, List<Long>>) = transaction {
        val q = database.productReleaseQueries
        q.keepDay(id, "${point.date}", point.open.toLong(), point.delivered.toLong())
        for ((place, numbers) in items) for (number in numbers) q.see(id, place.first, place.second, number, "${point.date}")
    }

    /** What a person said of two work items (product R23), the last answer last. */
    fun proposalAnswers(): List<AnsweredPair> = database.proposalQueries.answers { tracker, project, number, otherTracker, otherProject, otherNumber, answer, day ->
        AnsweredPair(ItemAddress(tracker, project, number), ItemAddress(otherTracker, otherProject, otherNumber), Said.valueOf(answer), day)
    }.executeAsList()

    /** Keeps the [answers], all of them or none, each in the place of what was said of the same two, in either order (product R23). */
    fun answerProposals(answers: List<AnsweredPair>) {
        transaction {
            for (one in answers) {
                forget(one.one, one.other)
                database.proposalQueries.answer(one.one.tracker, one.one.project, one.one.number, one.other.tracker, one.other.project, one.other.number, one.said.name, one.day)
            }
        }
        changed.incrementAndGet()
    }

    /** Forgets what was said of [one] and [other], in either order (product R70). */
    fun forgetProposalAnswer(one: ItemAddress, other: ItemAddress) {
        transaction { forget(one, other) }
        changed.incrementAndGet()
    }

    private fun forget(one: ItemAddress, other: ItemAddress) {
        for ((a, b) in listOf(one to other, other to one)) database.proposalQueries.forget(a.tracker, a.project, a.number, b.tracker, b.project, b.number)
    }

    /** The work items that a person took in "To do" (work-queues R43), in the order they were. */
    fun takenItems(): List<TakenItem> = database.takenQueries.taken { tracker, project, number, name, title, role, day -> TakenItem(ItemAddress(tracker, project, number), name, title, role, day) }.executeAsList()

    /** Keeps that a person took [one] in "To do" (work-queues R43); one taken before stays as it was. */
    fun take(one: TakenItem) {
        database.takenQueries.take(one.item.tracker, one.item.project, one.item.number, one.tracker, one.title, one.role, one.day)
        changed.incrementAndGet()
    }

    /** Forgets that [item] was taken (work-queues R43). */
    fun giveBack(item: ItemAddress) {
        database.takenQueries.giveBack(item.tracker, item.project, item.number)
        changed.incrementAndGet()
    }

    /** What was said of two accounts (product R74), the last answer last. */
    fun personAnswers(): List<AnsweredAccounts> = database.personQueries.answers { tracker, username, otherTracker, otherUsername, same, day ->
        AnsweredAccounts(Account(tracker, username), Account(otherTracker, otherUsername), same != 0L, day)
    }.executeAsList()

    /** Keeps the [answer] in the place of what was said of the same two accounts, in either order (product R74). */
    fun answerPerson(answer: AnsweredAccounts) = transaction {
        forgetPerson(answer.one, answer.other)
        database.personQueries.answer(answer.one.tracker, answer.one.username, answer.other.tracker, answer.other.username, if (answer.same) 1 else 0, answer.day)
    }

    /** Forgets what was said of [one] and [other], in either order (product R74). */
    fun forgetPerson(one: Account, other: Account) {
        database.personQueries.forget(one = one.tracker, name = one.username, other = other.tracker, otherName = other.username)
    }

    /** The last answer to each insight, in the order they were given (insights R11, R12). */
    fun insightAnswers(): List<Answered> = database.insightQueries.answers().executeAsList().mapNotNull { row ->
        kindOf(row.kind)?.let { Answered(it, row.subject, InsightAnswer.valueOf(row.answer), row.day, row.figure.toInt(), row.reason) }
    }

    /** The kind of that [name], `null` for one that only a newer HERMES knows (storage R3): its rows are read by no page. */
    private fun kindOf(name: String): InsightKind? = InsightKind.entries.firstOrNull { it.name == name }

    /** Keeps [answer] in the place of the one before to the same insight (insights R11). */
    fun answerInsight(answer: Answered) {
        database.insightQueries.answer(answer.kind.name, answer.subject, answer.answer.name, answer.day, answer.figure.toLong(), answer.reason)
    }

    /** Forgets the answer to the insight of that [kind] and [subject], which is shown again (insights R11). */
    fun forgetAnswer(kind: InsightKind, subject: String) {
        database.insightQueries.forgetAnswer(kind.name, subject)
    }

    /** What came of the answers to the insights, in the order they were given (insights R13); one that only a newer HERMES can read is left out (storage R3). */
    fun outcomes(): List<InsightOutcome> = database.insightQueries.outcomes().executeAsList().mapNotNull { row ->
        // A newer HERMES may name a kind, a fact or an outcome that this one does not know.
        runCatching { OUTCOMES.decodeFromString(InsightOutcome.serializer(), row.document).copy(id = row.id) }.getOrNull()
    }

    private fun openOutcome(kind: InsightKind, subject: String) = outcomes().firstOrNull { it.kind == kind && it.subject == subject && it.end == null }

    /** Keeps [one], what an insight said on the day of an answer (insights R13), in place of the case still open for it, unless this one has the same answer or its change was seen. */
    fun keepOutcome(one: InsightOutcome) = transaction {
        val open = openOutcome(one.kind, one.subject)
        if (open == null || open.change == null && open.answer != one.answer) {
            if (open != null) database.insightQueries.deleteOutcome(open.id)
            database.insightQueries.addOutcome(one.kind.name, one.subject, OUTCOMES.encodeToString(InsightOutcome.serializer(), one))
        }
    }

    /** Keeps what was read of [one] since (insights R13). */
    fun saveOutcome(one: InsightOutcome) {
        database.insightQueries.saveOutcome(OUTCOMES.encodeToString(InsightOutcome.serializer(), one), one.id)
    }

    /** Forgets the open case of an insight that was put aside and is shown again (insights R13), unless its change was seen. */
    fun forgetOutcome(kind: InsightKind, subject: String) = transaction {
        openOutcome(kind, subject)?.takeIf { it.change == null }?.let { database.insightQueries.deleteOutcome(it.id) }
        Unit
    }

    private fun releaseNote(id: Long, document: String, createdAt: Long, updatedAt: Long): ReleaseNote =
        Json.decodeFromString(ReleaseNote.serializer(), document).copy(id = id, createdAt = createdAt, updatedAt = updatedAt)

    override fun close() = driver.close()

    companion object {
        /** Backups kept per item, as in the reference (GRD-07, GRD-14). */
        const val BACKUPS_KEPT = 20

        private val OUTCOMES = Json { ignoreUnknownKeys = true }

        /** The setting of a project that keeps the day of its first refresh (storage R19). */
        private const val FIRST_READ_ON = "firstReadOn"

        /** The setting of a project that keeps when the history of the tracker was read (storage R25). */
        private const val HISTORY_READ_AT = "historyReadAt"

        /** The one that keeps when the data which that reading looked at was refreshed (storage R30). */
        private const val HISTORY_DATA_AT = "historyDataAt"

        /**
         * Opens [file], creating it or upgrading its schema in one transaction (storage R1, R2), once a copy of what it
         * held is kept (R36), or refuses it without writing (R3, R4). The version is read here, not by the driver's schema constructor, which would
         * open a newer file silently (storage § Decisions). With a [key], 32 bytes, the file is encrypted with it, and
         * only so (encryption R7): a file in clear, or one of another key, is refused with SQLite's error.
         */
        fun open(file: Path, clock: Clock = Clock.systemUTC(), key: ByteArray? = null): LocalStore {
            val driver = storeDriver(file, key)
            try {
                val database = HermesDatabase(driver)
                val schema = HermesDatabase.Schema
                // Before the transaction, in which SQLite copies nothing (R36).
                val held = driver.long("PRAGMA user_version")
                val copy = if (held in 1 until schema.version) UpgradeCopies.keep(file, held, key, LocalDate.now(clock.withZone(ZoneId.systemDefault()))) else null
                database.transaction {
                    val version = driver.long("PRAGMA user_version")
                    when {
                        version > schema.version -> throw StoreOpenException(
                            "The local database $file has schema version $version, newer than version ${schema.version} " +
                                "that this HERMES knows: open it with a newer HERMES.",
                        )
                        version == 0L && driver.long("SELECT count(*) FROM sqlite_master") > 0 -> throw StoreOpenException(
                            "The file $file is not a HERMES database: it holds tables but no schema version.",
                        )
                        version < schema.version -> {
                            schema.migrate(driver, version, schema.version)
                            driver.execute(null, "PRAGMA user_version = ${schema.version}", 0)
                        }
                    }
                }
                if (copy != null) UpgradeCopies.prune(file, copy)
                return LocalStore(driver, database, clock)
            } catch (e: Throwable) {
                driver.close()
                throw e
            }
        }

        /** The copy that this HERMES can go back to when a newer one upgraded [file] (storage R37); `null` when none did, or no copy is left. */
        fun copyBefore(file: Path, key: ByteArray? = null): Path? = UpgradeCopies.before(file, HermesDatabase.Schema.version, key)

        private fun JdbcSqliteDriver.long(sql: String): Long =
            executeQuery(null, sql, { cursor -> QueryResult.Value(if (cursor.next().value) cursor.getLong(0) ?: 0L else 0L) }, 0).value
    }
}
