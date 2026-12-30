package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.backlog.DURATION_KEPT_DAYS
import com.skohscripts.hermes.core.backlog.Stay
import com.skohscripts.hermes.core.backlog.holding
import com.skohscripts.hermes.core.cutover.Export
import com.skohscripts.hermes.core.cutover.ExportException
import com.skohscripts.hermes.core.cutover.ExportedBackup
import com.skohscripts.hermes.core.cutover.entryDayPlan
import com.skohscripts.hermes.core.cutover.parseExport
import com.skohscripts.hermes.core.history.HistoryEntry
import com.skohscripts.hermes.core.history.Outcome
import com.skohscripts.hermes.core.links.RequestLink
import com.skohscripts.hermes.core.links.workItemIds
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.releasenotes.ReleaseNote
import com.skohscripts.hermes.providers.requestLink
import com.skohscripts.hermes.providers.workItemLink
import com.skohscripts.hermes.storage.KeyUse
import com.skohscripts.hermes.storage.LocalStore
import com.skohscripts.hermes.storage.ProtectionFile
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import kotlin.time.Instant

/** The source of the entries of the history that the import brings (cutover-import R12). */
internal const val REFERENCE_SOURCE = "reference"

/** The trace of an import among the settings of the project (cutover-import R6). */
internal const val IMPORT_AT = "import.at"
private const val IMPORT_EXPORTED_AT = "import.exportedAt"

/**
 * `hermes import <file> [--profile PATH] [--write]` (cutover-import R3 to R5): reads the export of the reference,
 * checks that the application can take it, and prints what it writes, or would write without `--write`. The exit
 * code: 0 when the report was printed, 2 otherwise.
 */
internal fun importCommand(
    args: List<String>,
    env: Map<String, String>,
    out: (String) -> Unit,
    err: (String) -> Unit,
    clock: Clock = Clock.systemUTC(),
    /** Reads the passphrase of an encrypted installation on the terminal, without echo (encryption R5). */
    readPassphrase: () -> CharArray? = { null },
): Int {
    var file: String? = null
    var profilePath: String? = null
    var write = false
    fun usage(message: String): Int {
        err(message)
        err(USAGE)
        return 2
    }
    val rest = ArrayDeque(args)
    while (rest.isNotEmpty()) {
        val option = rest.removeFirst()
        when {
            option == "--write" -> write = true
            option == "--profile" -> profilePath = rest.removeFirstOrNull() ?: return usage("option --profile needs a value")
            option.startsWith("--") || file != null -> return usage("unknown option $option")
            else -> file = option
        }
    }
    if (file == null) return usage("import needs the file of the export")
    val export = try {
        parseExport(File(file).readText())
    } catch (e: IOException) {
        err("cannot read $file: ${e.message}")
        return 2
    } catch (e: ExportException) {
        err("export $file: ${e.message}")
        return 2
    }
    val path = profilePath ?: defaultProfilePath(env)
    val profile = loadProfile(path, err) ?: return 2
    val folder = dataDirectory(env)
    // The lock of the running application (desktop R3); a folder that cannot be written is said by the store.
    val lock = try {
        InstanceLock.take(folder) ?: return 2.also { err("HERMES runs on the data folder $folder: quit it, then run the import again.") }
    } catch (e: IOException) {
        null
    }
    try {
        // An encrypted installation opens with its passphrase; an undecided one works in clear, and decides nothing (encryption R5).
        val key = when (val standing = if (Files.isDirectory(folder)) doorState(folder) else DoorState.Undecided) {
            is DoorState.Locked -> {
                val typed = readPassphrase() ?: CharArray(0)
                try {
                    ProtectionFile.unlock(standing.protection, typed)?.of(KeyUse.CACHE) ?: return 2.also { err("This is not the passphrase of this installation.") }
                } finally {
                    typed.fill('\u0000')
                }
            }
            is DoorState.Broken -> return 2.also {
                err(standing.why?.let { "The key file of $folder cannot be used ($it): put the file back from a backup, or move the directory away to start over." }
                    ?: "The data of $folder is encrypted and its key file ${ProtectionFile.NAME} is missing: put the file back from a backup, or move the directory away to start over.")
            }
            else -> null
        }
        val store = openStore(env, err, clock, key) ?: return 2
        return store.use { import(export, profile, Json.parseToJsonElement(File(path).readText()), it, folder, write, out, err, clock) }
    } finally {
        lock?.release()
    }
}

/** The checks 3 to 5 of cutover-import R5, the plan of R7 to R13 and R17, its writes as one, and the report of R14 and R15. */
private fun import(
    export: Export,
    profile: Profile,
    profileJson: JsonElement,
    store: LocalStore,
    folder: Path,
    write: Boolean,
    out: (String) -> Unit,
    err: (String) -> Unit,
    clock: Clock,
): Int {
    val delivery = profile.deliveryTracker
    val tracker = delivery.apiUrl
    val project = delivery.project
    fun refused(sentence: String): Int {
        err(sentence)
        return 2
    }
    if (export.project.trim() != project.trim()) {
        return refused("The export is of the project ${export.project.trim()} and the profile of $project: take the export of the reference that follows $project.")
    }
    if (store.refreshedAt(tracker, project) == null) {
        return refused("The work items of $project were never refreshed: start HERMES, refresh, quit it, then run the import again.")
    }
    val again = "the import fills an application that has none, once. To start over, remove the data folder $folder, start HERMES and refresh."
    store.setting(tracker, project, IMPORT_AT)?.let { return refused("An export was imported on ${localTime(java.time.Instant.parse(it))}: $again") }
    if (LinkStore(store, delivery).all().isNotEmpty() || store.releaseNotes(tracker, project).isNotEmpty()) {
        return refused("The application already holds links or drafts of release notes of $project: $again")
    }

    val now = clock.instant()
    val today = LocalDate.ofInstant(now, ZoneId.systemDefault())
    fun time(text: String) = Instant.parse(text)

    // R7: the links, with the ratings that say something.
    val links = export.links.map { link ->
        RequestLink(
            link.request, workItemIds(link.workItems), link.parent, link.subject, link.status, link.batch, link.version, link.closedAt, link.updatedAt,
            link.followed, link.followedBefore, link.error, link.syncedAt?.let { time(it).toString() },
            link.reviews.filterValues { it.priority != null || it.comment.isNotBlank() }, link.arbitration,
        )
    }
    val numbersOut = export.links.sumOf { link -> link.workItems.split(',', ';').count { it.isNotBlank() } } - links.sumOf { it.workItems.size }
    val ratingsOut = export.links.sumOf { it.reviews.size } - links.sumOf { it.reviews.size }
    // R8: the drafts, in the order of their creation.
    val notes = export.releaseNotes.sortedBy { time(it.createdAt) }
    // R9.
    val days = entryDayPlan(export.entryDays, store.workItems(tracker, project), holding(profile.dependencies, delivery.workItemLink, requestLink = profile.requestLink), "$today")
    // R10.
    val oldest = "${today.minusDays(DURATION_KEPT_DAYS.toLong())}"
    val durations = export.stateDurations.filter { it.recordedOn >= oldest }
    // R11: the 20 newest of each work item, saved oldest first as the store counts them.
    fun newest(of: List<ExportedBackup>) = of.groupBy { it.item }.values.flatMap { one -> one.sortedBy { time(it.savedAt) }.takeLast(LocalStore.BACKUPS_KEPT) }.sortedBy { time(it.savedAt) }
    val backups = newest(export.descriptionBackups.workItems)
    val requestBackups = if (profile.requestTracker == null) emptyList() else newest(export.descriptionBackups.requests)
    // R12: a run starts at its first entry; an entry without run is one.
    val starts = export.history.filter { it.run != null }.groupBy { it.run }.mapValues { (_, entries) -> entries.minOf { time(it.at) }.toString() }
    val history = export.history.sortedBy { time(it.at) }.map { entry ->
        val at = time(entry.at).toString()
        HistoryEntry(starts[entry.run] ?: at, at, REFERENCE_SOURCE, Outcome.valueOf(entry.outcome.uppercase()), entry.text, null, entry.request)
    }
    // R17: the snapshots that the refreshes of this application recorded stay.
    val snapshots = export.snapshots.flatMap { snapshot -> snapshot.releases.filterKeys { it.isNotBlank() }.map { (release, count) -> Triple(snapshot.day, release, count) } }
    val recorded = snapshots.map { it.second }.distinct().associateWith { release -> store.releaseSnapshots(tracker, project, release).map { "${it.date}" }.toSet() }
    val newSnapshots = snapshots.filter { (day, release) -> day !in recorded.getValue(release) }

    if (write) {
        try {
            store.transaction {
                store.saveSetting(tracker, project, "links", Json.encodeToString(links))
                export.workbookImportedAt?.let { store.saveSetting(tracker, project, IMPORTED_AT, time(it).toString()) }
                for (note in notes) {
                    val draft = ReleaseNote(note.parents, note.title, note.sections, note.intro, note.extra, note.components)
                    store.createReleaseNote(tracker, project, draft, time(note.createdAt).toEpochMilliseconds(), time(note.updatedAt).toEpochMilliseconds())
                }
                store.setEntryDays(tracker, project, days.days)
                store.addStateDurations(tracker, project, durations.map { Stay(it.state, it.days, it.recordedOn) })
                fun save(tracker: String, project: String, of: List<ExportedBackup>) {
                    for (backup in of) store.saveDescriptionBackup(tracker, project, "${backup.item}", backup.description, java.time.Instant.ofEpochMilli(time(backup.savedAt).toEpochMilliseconds()))
                }
                save(tracker, project, backups)
                profile.requestTracker?.let { save(it.apiUrl, "", requestBackups) }
                store.addHistory(tracker, project, history)
                ToDoSettings(store, tracker, project).run {
                    queueLimit = export.toDo.queueLimit
                    initiatives = export.toDo.initiatives
                    otherWeight = export.toDo.otherWeight
                }
                if (export.share.token.isNotBlank()) {
                    store.saveSetting("", "", "shareToken", export.share.token)
                    store.saveSetting("", "", "shareBase", export.share.base)
                }
                for ((day, release, count) in newSnapshots) store.addSnapshot(tracker, project, day, release, count.open, count.closed)
                // The first write after an import is a deliberate act (dry-run R2), in the requests too.
                store.saveSetting(tracker, project, DRY_RUN, "on")
                profile.requestTracker?.let { store.saveSetting(it.apiUrl, "", DRY_RUN, "on") }
                store.saveSetting(tracker, project, IMPORT_AT, "$now")
                store.saveSetting(tracker, project, IMPORT_EXPORTED_AT, time(export.exportedAt).toString())
            }
        } catch (e: Exception) {
            // The store's own words: a constraint, a disk; never a value of the export.
            return refused("The import failed: ${e.message}. Nothing was written.")
        }
    }

    // R14: counts and numbers only, no text of the instance.
    val verb = if (write) "written" else "to write"
    fun kind(name: String, held: Int, kept: Int, vararg leftOut: Pair<Int, String>) {
        out("$name: $held in the export, $kept $verb")
        for ((count, reason) in leftOut) if (count > 0) out("  left out: $count $reason")
    }
    out("Export of ${localTime(java.time.Instant.parse(time(export.exportedAt).toString()))}, project $project.")
    kind(
        "links", export.links.size, links.size,
        numbersOut to "work item numbers that are not whole numbers above 0, or are given twice",
        ratingsOut to "ratings without priority and without comment",
    )
    out("  ${links.sumOf { it.reviews.size }} ratings and ${links.count { it.arbitration != null }} arbitrations; last workbook import: ${if (export.workbookImportedAt == null) "none" else "kept"}")
    kind("release note drafts", notes.size, notes.size)
    kind(
        "entry days", export.entryDays.sumOf { listOfNotNull(it.releaseSince, it.stateSince, it.blockedSince).size }, days.taken,
        days.notTaken to "days of another release, state or blocking than the cache shows, after today, or that are no calendar day",
        days.unknown to "work items that the cache does not hold",
    )
    kind("state durations", export.stateDurations.size, durations.size, export.stateDurations.size - durations.size to "recorded more than $DURATION_KEPT_DAYS days ago")
    kind(
        "description backups", export.descriptionBackups.workItems.size + export.descriptionBackups.requests.size, backups.size + requestBackups.size,
        export.descriptionBackups.workItems.size - backups.size to "beyond the ${LocalStore.BACKUPS_KEPT} newest of a work item",
        export.descriptionBackups.requests.size - requestBackups.size to
            if (profile.requestTracker == null) "of requests: the profile has no request tracker" else "beyond the ${LocalStore.BACKUPS_KEPT} newest of a request",
    )
    kind("history entries", export.history.size, history.size)
    out("  in ${history.map { it.run }.distinct().size} runs, shown as \"${catalogueText("history.source.$REFERENCE_SOURCE")}\"")
    out("\"To do\" page: queue limit ${export.toDo.queueLimit}, ${export.toDo.initiatives.size} initiatives, weight of the other themes ${export.toDo.otherWeight}, $verb")
    out(if (export.share.token.isBlank()) "share link: none in the export" else "share link: its token and its address, $verb")
    kind("snapshots", snapshots.size, newSnapshots.size, snapshots.size - newSnapshots.size to "that the store already has for that release and day")

    // R15: what the profile says otherwise; the profile is the owner's, nothing is changed.
    val differences = export.settings.mapNotNull { (key, theirs) ->
        val ours = key.split('.').fold<String, JsonElement?>(profileJson) { at, part -> (at as? JsonObject)?.get(part) }
        if (ours == theirs) null else "  $key: ${ours ?: "not set"} (the reference: $theirs)"
    }
    if (differences.isNotEmpty()) {
        out("The profile differs from the settings of the reference; nothing is changed:")
        differences.forEach(out)
    }
    val undeclared = links.flatMap { it.reviews.keys }.toSet() - profile.stakeholders.map { it.id }.toSet()
    if (undeclared.isNotEmpty()) {
        out("Stakeholders that ratings name and the profile does not declare: ${undeclared.sorted().joinToString()}. Their ratings are $verb, and shown once the profile declares them.")
    }
    out("Not imported: the roles and their passwords, the tokens of the trackers (hermes token set), the profile.")
    out(if (write) "Imported on ${localTime(now)}." else "Nothing was written: run again with --write.")
    return 0
}
