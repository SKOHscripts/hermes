package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.backlog.EntryDays
import com.skohscripts.hermes.core.backlog.StateDuration
import com.skohscripts.hermes.core.backlog.TrackedItem
import com.skohscripts.hermes.core.history.HistoryEntry
import com.skohscripts.hermes.core.history.Outcome
import com.skohscripts.hermes.core.history.historyRuns
import com.skohscripts.hermes.core.links.RequestLink
import com.skohscripts.hermes.core.priorities.Review
import com.skohscripts.hermes.core.profile.parseProfile
import com.skohscripts.hermes.core.queues.Initiative
import com.skohscripts.hermes.core.releasenotes.NoteSection
import com.skohscripts.hermes.core.releasenotes.ReleaseNote
import com.skohscripts.hermes.storage.DescriptionBackup
import com.skohscripts.hermes.storage.Encrypting
import com.skohscripts.hermes.storage.KeyUse
import com.skohscripts.hermes.storage.LocalStore
import com.skohscripts.hermes.storage.Protection
import com.skohscripts.hermes.storage.ProtectionFile
import com.skohscripts.hermes.storage.notInClear
import kotlinx.coroutines.test.runTest
import java.io.File
import java.nio.file.Files
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ImportCommandTest {
    private val dir = createTempDirectory("hermes-import")
    private val env = mapOf("XDG_DATA_HOME" to dir.resolve("data").toString())
    private val folder = dataDirectory(env)
    private val profilePath = File("../profiles/example.json").absolutePath
    private val profile = parseProfile(File(profilePath).readText())
    private val api = profile.deliveryTracker.apiUrl
    private val project = profile.deliveryTracker.project
    private val clock = Clock.fixed(Instant.parse("2026-03-18T10:00:00Z"), ZoneOffset.UTC)
    private val out = mutableListOf<String>()
    private val err = mutableListOf<String>()
    private val file = dir.resolve("export.json").toFile()

    private fun <T> store(block: (LocalStore) -> T): T {
        Files.createDirectories(folder)
        return LocalStore.open(folder.resolve("hermes.db"), clock).use(block)
    }

    /** The cache after a refresh on the day of the import: every item entered what it holds on the same days. */
    private fun refreshed(vararg items: WorkItem = arrayOf(item(1, "0.2", "state::doing"))) = store { store ->
        store.replaceProjectCache(api, project, items.toList(), emptyList(), track = { _, item, _ ->
            TrackedItem(item.copy(releaseSince = "2026-03-01", stateSince = "2026-03-02", blockedSince = "2026-03-03".takeIf { "state::blocked" in item.labels }))
        })
    }

    private fun item(number: Long, milestone: String?, vararg labels: String) = WorkItem(number, "Item $number", WorkItemState.OPEN, "", labels = labels.toList(), milestone = milestone)

    private fun run(text: String, vararg options: String, profile: String = profilePath): Int {
        out.clear()
        err.clear()
        file.writeText(text)
        return importCommand(listOf(file.path, "--profile", profile) + options, env, out::add, err::add, clock)
    }

    private fun export(
        project: String = this.project,
        links: String = "",
        workbook: String = "null",
        notes: String = "",
        days: String = "",
        durations: String = "",
        backups: String = "",
        requestBackups: String = "",
        history: String = "",
        toDo: String = """{"queueLimit": 10, "initiatives": [], "otherWeight": 1}""",
        share: String = """{"token": "", "base": ""}""",
        snapshots: String = "",
        settings: String = "",
    ) = """{"format": 1, "exportedAt": "2026-03-17T18:00:00Z", "project": "$project", "links": [$links], "workbookImportedAt": $workbook,
        "releaseNotes": [$notes], "entryDays": [$days], "stateDurations": [$durations],
        "descriptionBackups": {"workItems": [$backups], "requests": [$requestBackups]}, "history": [$history], "toDo": $toDo, "share": $share,
        "snapshots": [$snapshots], "settings": {$settings}}"""

    private fun link(request: Long, workItems: String = "", reviews: String = "{}", arbitration: String = "null") =
        """{"request": $request, "workItems": "$workItems", "parent": null, "subject": "A private subject", "status": "Open", "batch": "Batch A", "version": null,
            "closedAt": null, "updatedAt": null, "followed": {}, "followedBefore": {}, "error": null, "syncedAt": null, "reviews": $reviews, "arbitration": $arbitration}"""

    private fun note(title: String, createdAt: String, updatedAt: String = createdAt) =
        """{"parents": [7], "title": "$title", "intro": "", "sections": [], "components": [], "extra": "", "createdAt": "$createdAt", "updatedAt": "$updatedAt"}"""

    private fun entry(at: String, run: String?, outcome: String = "ok", request: Long? = null, text: String = "A private line") =
        """{"at": "$at", "run": ${run?.let { "\"$it\"" }}, "outcome": "$outcome", "request": $request, "text": "$text"}"""

    private fun backup(item: Long, savedAt: String, description: String = "A private description") = """{"item": $item, "description": "$description", "savedAt": "$savedAt"}"""

    private fun snapshot(day: String, release: String, open: Int, closed: Int) = """{"day": "$day", "releases": {"$release": {"open": $open, "closed": $closed}}}"""

    /** Everything the import may change, read from the store. */
    private fun kept(): List<Any?> = store { store ->
        listOf(
            LinkStore(store, profile.deliveryTracker).all(), store.importedAt(profile), store.releaseNotes(api, project), store.workItems(api, project),
            store.stateDurations(api, project), store.descriptionBackups(api, project, "1"), store.history(api, project, 10),
            ToDoSettings(store, api, project).queueLimit, store.setting("", "", "shareToken"), store.releaseSnapshots(api, project, "0.2"),
            store.setting(api, project, IMPORT_AT), store.setting(api, project, "import.exportedAt"),
        )
    }

    private val every by lazy {
        export(
            links = link(101, "1"), workbook = "\"2026-03-10T08:00:00Z\"", notes = note("Version 0.2", "2026-02-02T10:00:00Z"),
            days = """{"item": 1, "release": "0.2", "releaseSince": "2026-01-10", "state": null, "stateSince": null, "blocked": false, "blockedSince": null}""",
            durations = """{"state": "state::ready", "days": 4, "recordedOn": "2026-02-20"}""", backups = backup(1, "2026-01-05T10:00:00Z"),
            history = entry("2026-03-16T07:30:00Z", "a1"), toDo = """{"queueLimit": 8, "initiatives": [], "otherWeight": 1}""",
            share = """{"token": "invented-share-token", "base": "https://hermes.example.org"}""", snapshots = snapshot("2026-03-10", "0.2", 5, 3),
        )
    }

    /**
     * cutover-import R3, R4: without --write the report is printed and the store is as it was; with it, a write that
     * fails keeps nothing; the command line asks for the file and knows its options.
     */
    @Test
    fun writesOnlyWhenAsked() = runTest {
        refreshed()
        val before = kept()
        assertEquals(0, run(every))
        assertEquals("Nothing was written: run again with --write.", out.last())
        assertEquals(emptyList(), err)
        assertEquals(before, kept())

        // The same release and day twice: the second write of it fails, after every other kind was written.
        assertEquals(2, run(every.replace(snapshot("2026-03-10", "0.2", 5, 3), snapshot("2026-03-10", "0.2", 5, 3) + "," + snapshot("2026-03-10", "0.2", 6, 3)), "--write"))
        assertTrue(err.single().startsWith("The import failed: ") && err.single().endsWith(". Nothing was written."), "$err")
        assertEquals(emptyList(), out)
        assertEquals(before, kept())

        assertEquals(0, run(every, "--write"))
        assertEquals("Imported on ${localTime(clock.instant())}.", out.last())
        assertNotEquals(before, kept())

        suspend fun launched(vararg args: String): List<String> {
            err.clear()
            assertEquals(Launch.Exit(2), launch(listOf("import") + args, env, MemoryKeyring(), out::add, err::add) { null })
            return err.toList()
        }
        assertEquals(listOf("import needs the file of the export", USAGE), launched())
        assertEquals(listOf("import needs the file of the export", USAGE), launched("--write"))
        assertEquals(listOf("unknown option --force", USAGE), launched(file.path, "--force"))
        assertEquals(listOf("unknown option other.json", USAGE), launched(file.path, "other.json"))
        assertEquals(listOf("option --profile needs a value", USAGE), launched(file.path, "--profile"))
        assertTrue(launched("${file.path}.missing").single().startsWith("cannot read ${file.path}.missing: "))
        assertTrue("hermes import FILE [--profile PATH] [--write]" in USAGE)
    }

    /**
     * encryption R5: on an encrypted installation, the import asks for the passphrase on the terminal: the right one
     * opens the cache with its key, a wrong one, or none, stops with code 2 and changes nothing; what was typed is
     * cleared; a missing key file is said, and nothing is asked.
     */
    @Test
    fun asksForThePassphrase() = runTest {
        createDataDirectory(folder)
        val (protection, installation) = ProtectionFile.choose("correct horse battery".toCharArray(), 1_000)
        Encrypting(folder).encrypt(protection, installation)
        val key = installation.of(KeyUse.CACHE)
        val cache = folder.resolve("hermes.db")
        fun <T> opened(block: (LocalStore) -> T): T = LocalStore.open(cache, clock, key).use(block)
        opened { store ->
            store.replaceProjectCache(api, project, listOf(item(1, "0.2", "state::doing")), emptyList(), track = { _, item, _ ->
                TrackedItem(item.copy(releaseSince = "2026-03-01", stateSince = "2026-03-02"))
            })
        }
        fun links() = opened { LinkStore(it, profile.deliveryTracker).all().map { link -> link.request } }
        var asked = 0
        val typed = mutableListOf<CharArray>()
        fun run(passphrase: String?, vararg options: String): Int {
            out.clear()
            err.clear()
            file.writeText(export(links = link(4021, "1")))
            return importCommand(listOf(file.path, "--profile", profilePath) + options, env, out::add, err::add, clock) {
                asked++
                passphrase?.toCharArray()?.also(typed::add)
            }
        }
        val before = Files.readAllBytes(cache).toList()
        for (wrong in listOf("correct horse batterx", "", null)) {
            assertEquals(2, run(wrong, "--write"), "$wrong")
            assertEquals(listOf("This is not the passphrase of this installation."), err)
            assertEquals(emptyList(), out)
        }
        assertEquals(before, Files.readAllBytes(cache).toList())
        assertEquals(emptyList(), links())

        assertEquals(0, run("correct horse battery"))
        assertEquals("Nothing was written: run again with --write.", out.last())
        assertEquals(emptyList(), links())
        assertEquals(0, run("correct horse battery", "--write"))
        assertEquals(emptyList(), err)
        assertEquals(listOf(4021L), links())
        assertEquals(5, asked)
        assertTrue(typed.all { characters -> characters.all { it == '\u0000' } }, "what was typed is cleared")
        assertTrue(notInClear(cache), "the cache stays encrypted")

        // The launcher reads the passphrase on the terminal of the machine.
        out.clear()
        val machine = Machine(appPath = null, readPassphrase = { "correct horse batterx".toCharArray() }) { }
        assertEquals(Launch.Exit(2), launch(listOf("import", file.path, "--profile", profilePath), env, MemoryKeyring(), out::add, err::add, machine) { null })
        assertEquals(listOf("This is not the passphrase of this installation."), err)

        // Without its key file, the installation is not asked for a passphrase that could open nothing.
        Files.delete(folder.resolve(ProtectionFile.NAME))
        assertEquals(2, run("correct horse battery", "--write"))
        assertEquals(listOf("The data of $folder is encrypted and its key file protection.json is missing: put the file back from a backup, or move the directory away to start over."), err)
        assertEquals(5, asked)
    }

    /** encryption R5, R15: an installation in clear, or one that never chose, is imported as before: no passphrase is asked, and the import decides nothing. */
    @Test
    fun asksNoPassphraseInClear() = runTest {
        refreshed()
        var asked = 0
        fun run(): Int {
            out.clear()
            file.writeText(export(links = link(4021, "1")))
            return importCommand(listOf(file.path, "--profile", profilePath), env, out::add, err::add, clock) { null.also { asked++ } }
        }
        assertEquals(0, run())
        assertEquals(Protection.Undecided, ProtectionFile.read(folder))
        inClear(env)
        assertEquals(0, run())
        assertEquals(Protection.Clear, ProtectionFile.read(folder))
        assertEquals(0, asked)
        assertEquals(emptyList(), err)
    }

    /**
     * cutover-import R5, R6: an export that cannot be read is refused before any check; then the profile, the running
     * application, the project, the refresh and the empty application are checked in this order, each with its
     * sentence; an import leaves the trace that refuses the next one.
     */
    @Test
    fun checksBeforeItWrites() {
        assertEquals(2, run(export().replace("\"format\": 1", "\"format\": 2"), "--write", profile = "$dir/missing.json"))
        assertEquals(listOf("export ${file.path}: $.format: 1 is expected"), err)

        // 1. The profile, before anything of the data folder.
        assertEquals(2, run(export("another/project"), "--write", profile = "$dir/missing.json"))
        assertEquals(listOf("no profile at $dir/missing.json: start HERMES once without --profile, which writes a first one, or run hermes --demo"), err)
        assertFalse(Files.exists(folder))

        // 2. No HERMES runs on the data folder.
        val lock = InstanceLock.take(folder)!!
        assertEquals(2, run(export("another/project"), "--write"))
        assertEquals(listOf("HERMES runs on the data folder $folder: quit it, then run the import again."), err)
        lock.release()

        // 3. The project, read without the spaces around it, before the refresh.
        assertEquals(2, run(export("another/project"), "--write"))
        assertEquals(listOf("The export is of the project another/project and the profile of $project: take the export of the reference that follows $project."), err)

        // 4. The cache was never refreshed.
        assertEquals(2, run(export(" $project "), "--write"))
        assertEquals(listOf("The work items of $project were never refreshed: start HERMES, refresh, quit it, then run the import again."), err)
        refreshed()

        // 5. Links or drafts are there already.
        val again = "the import fills an application that has none, once. To start over, remove the data folder $folder, start HERMES and refresh."
        store { it.saveSetting(api, project, "links", "[{\"request\":5}]") }
        assertEquals(2, run(export(), "--write"))
        assertEquals(listOf("The application already holds links or drafts of release notes of $project: $again"), err)
        store { it.saveSetting(api, project, "links", "[]") }
        val draft = store { it.createReleaseNote(api, project, ReleaseNote(listOf(7), "Version 0.2", emptyList())) }
        assertEquals(2, run(export(), "--write"))
        assertEquals(listOf("The application already holds links or drafts of release notes of $project: $again"), err)
        store { it.deleteReleaseNote(api, project, draft) }
        assertEquals(null, store { it.setting(api, project, IMPORT_AT) })

        // An export with nothing in a kind is imported, and leaves its trace: the next one is refused, written or not.
        assertEquals(0, run(export(), "--write"))
        assertEquals("2026-03-18T10:00:00Z" to "2026-03-17T18:00:00Z", store { it.setting(api, project, IMPORT_AT) to it.setting(api, project, "import.exportedAt") })
        for (options in listOf(arrayOf("--write"), emptyArray())) {
            assertEquals(2, run(export(), *options))
            assertEquals(listOf("An export was imported on ${localTime(clock.instant())}: $again"), err)
        }
    }

    /** dry-run R2: an import that writes turns the dry run on, that of the requests too, whatever was chosen before; one that only says what it would do leaves the choice. */
    @Test
    fun turnsTheDryRunOn() {
        refreshed()
        val modes = listOf(api to project, "https://requests.example.org" to "")
        fun kept() = modes.map { (tracker, of) -> store { it.setting(tracker, of, DRY_RUN) } }
        for ((tracker, of) in modes) store { it.saveSetting(tracker, of, DRY_RUN, "off") }
        assertEquals(0, run(export()))
        assertEquals(listOf("off", "off"), kept())
        assertEquals(0, run(export(), "--write"))
        assertEquals(listOf("on", "on"), kept())
    }

    /**
     * cutover-import R7, R8: the links are read back as the pages read them, with their work items, what the last sync
     * read, the ratings that say something and the arbitration, and the time of the last workbook import; the drafts
     * get the numbers of the store in the order of their creation, and keep their times.
     */
    @Test
    fun importsLinksAndDrafts() {
        refreshed()
        val first = """{"request": 102, "workItems": "3, 1;x,0,3", "parent": 101, "subject": "Export fails", "status": "Closed", "batch": "Batch A", "version": "1.2",
            "closedAt": "2026-02-01", "updatedAt": "2026-03-01T09:00:00Z", "followed": {"Severity": "major"}, "followedBefore": {"Severity": "minor"},
            "error": "request not found", "syncedAt": "2026-03-16T08:30:00+01:00",
            "reviews": {"amy": {"priority": 0, "comment": "Blocks a customer"}, "bo": {"priority": null, "comment": " "}, "cy": {"comment": "Later"}}, "arbitration": 1}"""
        val drafts = """{"parents": [7, 9], "title": "Version 1.2", "intro": "What changes", "sections": [{"item": 8, "heading": "Exports", "body": "Faster", "order": 1, "included": false}],
            "components": [{"software": "app", "version": "1.2"}], "extra": "Thanks", "createdAt": "2026-02-02T10:00:00Z", "updatedAt": "2026-02-03T11:30:00Z"},
            ${note("Version 1.1", "2026-01-02T10:00:00Z", "2026-03-01T10:00:00Z")}"""
        assertEquals(0, run(export(links = "$first, ${link(101)}", workbook = "\"2026-03-10T09:00:00+01:00\"", notes = drafts), "--write"))
        assertEquals(emptyList(), err)
        store { store ->
            assertEquals(
                listOf(
                    RequestLink(101, subject = "A private subject", status = "Open", batch = "Batch A"),
                    RequestLink(
                        102, listOf(3, 1), 101, "Export fails", "Closed", "Batch A", "1.2", "2026-02-01", "2026-03-01T09:00:00Z", mapOf("Severity" to "major"), mapOf("Severity" to "minor"),
                        "request not found", "2026-03-16T07:30:00Z", mapOf("amy" to Review(0, "Blocks a customer"), "cy" to Review(null, "Later")), 1,
                    ),
                ),
                LinkStore(store, profile.deliveryTracker).all(),
            )
            assertEquals("2026-03-10T08:00:00Z", store.importedAt(profile))
            fun millis(time: String) = Instant.parse(time).toEpochMilli()
            assertEquals(
                listOf(
                    // The most recently saved first, as the page lists them.
                    ReleaseNote(listOf(7), "Version 1.1", emptyList(), id = 1, createdAt = millis("2026-01-02T10:00:00Z"), updatedAt = millis("2026-03-01T10:00:00Z")),
                    ReleaseNote(
                        listOf(7, 9), "Version 1.2", listOf(NoteSection(8, "Exports", "Faster", 1, false)), "What changes", "Thanks", listOf(mapOf("software" to "app", "version" to "1.2")),
                        2, millis("2026-02-02T10:00:00Z"), millis("2026-02-03T11:30:00Z"),
                    ),
                ),
                store.releaseNotes(api, project),
            )
        }
    }

    /**
     * cutover-import R9, R10, R17: the days of the export are set on the cached items for what the cache shows, the
     * others staying; the durations join those of the store within the days kept; a snapshot is added unless the store
     * has one for that release and day.
     */
    @Test
    fun importsTheDays() {
        refreshed(item(1, "0.2", "state::doing"), item(2, "0.3", "state::blocked"), item(3, "0.2"))
        fun days(item: Long, release: String?, releaseSince: String?, state: String?, stateSince: String?, blocked: Boolean, blockedSince: String?) =
            """{"item": $item, "release": ${release?.let { "\"$it\"" }}, "releaseSince": ${releaseSince?.let { "\"$it\"" }}, "state": ${state?.let { "\"$it\"" }},
                "stateSince": ${stateSince?.let { "\"$it\"" }}, "blocked": $blocked, "blockedSince": ${blockedSince?.let { "\"$it\"" }}}"""
        val text = export(
            days = listOf(
                // The same release; another state since.
                days(1, "0.2", "2026-01-10", "state::ready", "2026-02-01", false, null),
                // Another release since; the same state, which is the blocking of this profile.
                days(2, "0.2", "2026-01-11", "State::Blocked", "2026-02-02", true, "2026-02-03"),
                // A day after the import.
                days(3, "0.2", "2026-03-19", null, null, false, null),
                days(9, "0.2", "2026-01-12", null, null, false, null),
            ).joinToString(),
            durations = listOf("state::ready" to "2026-02-20", "state::doing" to "2024-09-14", "state::review" to "2024-09-13").joinToString { (state, day) -> """{"state": "$state", "days": 4, "recordedOn": "$day"}""" },
            snapshots = """{"day": "2026-03-10", "releases": {"0.2": {"open": 5, "closed": 3}, "0.1": {"open": 0, "closed": 9}, "": {"open": 2, "closed": 0}}},
                ${snapshot("2026-03-18", "0.2", 9, 9)}""",
        )
        assertEquals(0, run(text, "--write"))
        assertEquals(emptyList(), err)
        store { store ->
            assertEquals(
                listOf(EntryDays("2026-01-10", "2026-03-02", null), EntryDays("2026-03-01", "2026-02-02", "2026-02-03"), EntryDays("2026-03-01", "2026-03-02", null)),
                store.workItems(api, project).map { EntryDays(it.releaseSince, it.stateSince, it.blockedSince) },
            )
            assertEquals(listOf(StateDuration("state::doing", 4), StateDuration("state::ready", 4)), store.stateDurations(api, project))
            // The snapshot of the refresh of this application stays.
            assertEquals(listOf("2026-03-10" to 5, "2026-03-18" to 2), store.releaseSnapshots(api, project, "0.2").map { "${it.date}" to it.open })
            assertEquals(listOf("2026-03-10" to 9), store.releaseSnapshots(api, project, "0.1").map { "${it.date}" to it.delivered })
            assertEquals(emptyList(), store.releaseSnapshots(api, project, ""))
        }
    }

    /**
     * cutover-import R11, R12, R13: the backups of work items keep their times, the 20 newest of an item only; the
     * history keeps its runs under the source of the reference; the settings of the "To do" page and the share link
     * become those of the application.
     */
    @Test
    fun importsTheRest() {
        refreshed()
        val many = (1..21).joinToString { backup(1, "2026-01-%02dT10:00:00Z".format(22 - it), "Description $it") }
        val text = export(
            backups = "$many, ${backup(2, "2025-12-01T10:00:00+01:00", "Other")}", requestBackups = backup(101, "2026-01-06T10:00:00Z"),
            history = listOf(
                entry("2026-03-16T07:30:02Z", "a1", "error", 101, "Second"), entry("2026-03-16T07:30:01Z", "a1", "ok", null, "First"),
                entry("2026-03-15T06:00:00.250Z", null, "info", null, "Alone"), entry("2026-03-15T06:00:00.250001Z", null, "info", null, "Alone too"),
            ).joinToString(),
            toDo = """{"queueLimit": 8, "initiatives": [{"name": "Exports", "themes": ["export", "pdf"], "weight": 2}], "otherWeight": 3}""",
            share = """{"token": "invented-share-token", "base": "https://hermes.example.org"}""",
        )
        assertEquals(0, run(text, "--write"))
        assertEquals(emptyList(), err)
        store { store ->
            val backups = store.descriptionBackups(api, project, "1")
            assertEquals(LocalStore.BACKUPS_KEPT, backups.size)
            // Newest first; the oldest of the 21, saved on 1 January, is not kept.
            assertEquals(DescriptionBackup("Description 1", Instant.parse("2026-01-21T10:00:00Z")), backups.first())
            assertEquals(DescriptionBackup("Description 20", Instant.parse("2026-01-02T10:00:00Z")), backups.last())
            assertEquals(listOf(DescriptionBackup("Other", Instant.parse("2025-12-01T09:00:00Z"))), store.descriptionBackups(api, project, "2"))
            assertEquals(emptyList(), store.descriptionBackups(api, project, "101"))
            assertEquals(listOf(Instant.parse("2026-01-06T10:00:00Z")), store.descriptionBackups("https://requests.example.org", "", "101").map { it.savedAt })

            val runs = historyRuns(store.history(api, project, 100))
            assertEquals(listOf("2026-03-16T07:30:01Z", "2026-03-15T06:00:00.250001Z", "2026-03-15T06:00:00.250Z"), runs.map { it.start })
            assertEquals(setOf(REFERENCE_SOURCE), runs.map { it.source }.toSet())
            assertEquals(
                listOf(
                    HistoryEntry("2026-03-16T07:30:01Z", "2026-03-16T07:30:01Z", REFERENCE_SOURCE, Outcome.OK, "First"),
                    HistoryEntry("2026-03-16T07:30:01Z", "2026-03-16T07:30:02Z", REFERENCE_SOURCE, Outcome.ERROR, "Second", request = 101),
                ),
                runs.first().entries,
            )
            assertEquals("the Python version (import)", message("history.source.${runs.first().source}"))

            val toDo = ToDoSettings(store, api, project)
            assertEquals(Triple(8, listOf(Initiative("Exports", listOf("export", "pdf"), 2)), 3), Triple(toDo.queueLimit, toDo.initiatives, toDo.otherWeight))
            assertEquals("invented-share-token" to "https://hermes.example.org", store.setting("", "", "shareToken") to store.setting("", "", "shareBase"))
        }
    }

    /**
     * cutover-import R14, R15: the report counts each kind, what is written and what is left out with its reason,
     * lists the keys the profile gives another value and the stakeholders it does not declare, says what is not
     * imported, and prints no text of the instance.
     */
    @Test
    fun reportsWhatItDid() {
        refreshed()
        val text = export(
            links = "${link(101, "1, x, 1", """{"amy": {"priority": 0, "comment": "A private comment"}, "zed": {"priority": 1}, "bo": {"priority": null, "comment": ""}}""", "2")}, ${link(102)}",
            workbook = "\"2026-03-10T08:00:00Z\"",
            notes = note("A private title", "2026-02-02T10:00:00Z"),
            days = """{"item": 1, "release": "0.2", "releaseSince": "2026-01-10", "state": "state::ready", "stateSince": "2026-02-01", "blocked": false, "blockedSince": null},
                {"item": 9, "release": "0.2", "releaseSince": "2026-01-12", "state": null, "stateSince": null, "blocked": false, "blockedSince": null}""",
            durations = """{"state": "state::ready", "days": 4, "recordedOn": "2026-02-20"}, {"state": "state::ready", "days": 4, "recordedOn": "2024-09-13"}""",
            backups = (1..21).joinToString { backup(1, "2026-01-%02dT10:00:00Z".format(it)) }, requestBackups = backup(101, "2026-01-06T10:00:00Z"),
            history = "${entry("2026-03-16T07:30:01Z", "a1")}, ${entry("2026-03-16T07:30:02Z", "a1")}, ${entry("2026-03-15T06:00:00Z", null)}",
            toDo = """{"queueLimit": 8, "initiatives": [{"name": "A private initiative", "themes": ["export"], "weight": 2}], "otherWeight": 3}""",
            share = """{"token": "invented-share-token", "base": "https://hermes.example.org"}""",
            snapshots = "${snapshot("2026-03-10", "0.2", 5, 3)}, ${snapshot("2026-03-18", "0.2", 9, 9)}",
            settings = """"deliveryTracker.project": "$project", "deliveryTracker.apiUrl": "https://gitlab.example.org/api/v3", "priorities.owner": "amy",
                "priorities.stakeholders": ["bo=Bo Chen", "amy=Amy Lind*2"], "forecast.unknown.key": 3""",
        )
        fun report(verb: String, last: String) = listOf(
            "Export of ${localTime(Instant.parse("2026-03-17T18:00:00Z"))}, project $project.",
            "links: 2 in the export, 2 $verb",
            "  left out: 2 work item numbers that are not whole numbers above 0, or are given twice",
            "  left out: 1 ratings without priority and without comment",
            "  2 ratings and 1 arbitrations; last workbook import: kept",
            "release note drafts: 1 in the export, 1 $verb",
            "entry days: 3 in the export, 1 $verb",
            "  left out: 1 days of another release, state or blocking than the cache shows, after today, or that are no calendar day",
            "  left out: 1 work items that the cache does not hold",
            "state durations: 2 in the export, 1 $verb",
            "  left out: 1 recorded more than 550 days ago",
            "description backups: 22 in the export, 21 $verb",
            "  left out: 1 beyond the 20 newest of a work item",
            "history entries: 3 in the export, 3 $verb",
            "  in 2 runs, shown as \"the Python version (import)\"",
            "\"To do\" page: queue limit 8, 1 initiatives, weight of the other themes 3, $verb",
            "share link: its token and its address, $verb",
            "snapshots: 2 in the export, 1 $verb",
            "  left out: 1 that the store already has for that release and day",
            "The profile differs from the settings of the reference; nothing is changed:",
            "  deliveryTracker.apiUrl: \"https://gitlab.example.org/api/v4\" (the reference: \"https://gitlab.example.org/api/v3\")",
            "  priorities.stakeholders: [\"amy=Amy Lind*2\",\"bo=Bo Chen\",\"cy=Cy Moreau\"] (the reference: [\"bo=Bo Chen\",\"amy=Amy Lind*2\"])",
            "  forecast.unknown.key: not set (the reference: 3)",
            "Stakeholders that ratings name and the profile does not declare: zed. Their ratings are $verb, and shown once the profile declares them.",
            "Not imported: the roles and their passwords, the tokens of the trackers (hermes token set), the profile.",
            last,
        )
        assertEquals(0, run(text))
        assertEquals(report("to write", "Nothing was written: run again with --write."), out)
        assertEquals(0, run(text, "--write"))
        assertEquals(report("written", "Imported on ${localTime(clock.instant())}."), out)
        assertFalse(out.any { "private" in it || "invented-share-token" in it }, "$out")
    }
}
