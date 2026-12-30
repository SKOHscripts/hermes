package com.skohscripts.hermes.storage

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlSchema
import com.skohscripts.hermes.storage.db.HermesDatabase
import com.skohscripts.hermes.storage.learning.LearningDatabase
import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.io.path.createTempDirectory
import kotlin.io.path.name
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UpgradeCopiesTest {
    private val current = HermesDatabase.Schema.version
    private val mark = "Zanzibar-7731"
    private val installation = ProtectionFile.choose("correct horse battery".toCharArray(), 1_000).second
    private val cacheKey = installation.of(KeyUse.CACHE)

    private fun on(day: String): Clock = Clock.fixed(Instant.parse("${day}T12:00:00Z"), ZoneId.systemDefault())

    private fun execute(connection: Connection, vararg statements: String) = connection.createStatement().use { s -> statements.forEach(s::execute) }

    /** A cache of [version], or a learning base with its [schema], in a folder of its own, with [rows] rows in each of its tables. */
    private fun old(
        version: Long = 11, key: ByteArray? = null, rows: Int = 3, dir: Path = createTempDirectory("upgrade-copies-test"),
        name: String = "hermes.db", schema: SqlSchema<QueryResult.Value<Unit>> = HermesDatabase.Schema,
    ): Path {
        val file = dir.resolve(name)
        storeDriver(file, key).use { driver -> schema.migrate(driver, 0, version) }
        connection(file, key).use { c ->
            c.autoCommit = false
            for (table in Rows.tables(c)) for (row in 1..rows) {
                val types = c.createStatement().use { s -> s.executeQuery("PRAGMA table_info($table)").use { found -> buildList { while (found.next()) add(found.getString("name") to found.getString("type")) } } }
                execute(c, "INSERT INTO $table (${types.joinToString { it.first }}) VALUES (${types.joinToString { (name, type) -> if (type == "TEXT") "'$mark $table $name $row'" else "$row" }})")
            }
            c.commit()
            c.autoCommit = true
            execute(c, "PRAGMA user_version = $version")
        }
        return file
    }

    /** Every row of [file], in words, and its version. */
    private fun rows(file: Path, key: ByteArray? = null): Pair<Long, Map<String, List<String>>> = connection(file, key).use { c ->
        val version = c.createStatement().use { s -> s.executeQuery("PRAGMA user_version").use { it.next(); it.getLong(1) } }
        version to Rows.tables(c).associateWith { table ->
            c.createStatement().use { s -> s.executeQuery("SELECT * FROM $table ORDER BY rowid").use { found -> buildList { while (found.next()) add((1..found.metaData.columnCount).joinToString { "${found.getObject(it)}" }) } } }
        }
    }

    private fun copies(file: Path): List<String> = file.resolveSibling("backups").let { of -> if (Files.isDirectory(of)) Files.list(of).use { all -> all.map { it.name }.sorted().toList() } else emptyList() }

    private fun copy(file: Path, name: String): Path = file.resolveSibling("backups").resolve(name)

    private fun open(file: Path, key: ByteArray? = null, day: String = "2026-12-29") = LocalStore.open(file, on(day), key)

    /**
     * storage R36: a file of an older version, in clear then encrypted, gives one copy before its upgrade, named by its
     * version and the day, which holds each of its rows and opens with its key alone; a second start, a new file and a
     * current one give none.
     */
    @Test
    fun keepsACopyBeforeAnUpgrade() {
        for (key in listOf(null, cacheKey)) {
            val file = old(key = key)
            val before = rows(file, key)
            assertEquals(11L to 12, before.first to before.second.size)
            repeat(2) { open(file, key, "2026-12-${29 + it}").use { store -> assertEquals("$mark setting value 2", store.setting("$mark setting tracker 2", "$mark setting project 2", "$mark setting key 2")) } }
            assertEquals(listOf("hermes-v11-2026-12-29.db"), copies(file))
            assertEquals(current, rows(file, key).first)
            val copy = copy(file, "hermes-v11-2026-12-29.db")
            assertEquals(before, rows(copy, key))
            assertEquals(key != null, notInClear(copy))
            if (key != null) for (other in listOf(null, installation.of(KeyUse.COPIES))) assertFails { rows(copy, other) }

            // Put back in the place of the file, it is the file as it was, which the HERMES before opens.
            Files.move(copy, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            assertEquals(before, rows(file, key))
        }
        val fresh = createTempDirectory("upgrade-copies-test").resolve("hermes.db")
        repeat(2) { open(fresh).use { store -> store.saveSetting("t", "p", "k", "v") } }
        assertEquals(emptyList(), copies(fresh))
    }

    /** storage R36: whatever the version that a file holds, back to the first one, its copy holds its rows. */
    @Test
    fun keepsACopyOfEachVersion() {
        for (version in 1 until current) {
            val file = old(version)
            val before = rows(file)
            open(file).close()
            assertEquals(listOf("hermes-v$version-2026-12-29.db"), copies(file))
            assertEquals(before, rows(copy(file, "hermes-v$version-2026-12-29.db")))
        }
    }

    /**
     * storage R36: a file that was not closed properly gives a copy with its last rows: those that only a write-ahead
     * log holds, and, beside a rollback journal, the rows as they were before the write that never ended.
     */
    @Test
    fun missesNoRowOfAFileNotClosed() {
        for (key in listOf(null, cacheKey)) {
            for (log in listOf(true, false)) {
                val running = old(key = key, rows = 400)
                val stopped = createTempDirectory("upgrade-copies-test").resolve("hermes.db")
                val expected = connection(running, key).use { c ->
                    if (log) execute(c, "PRAGMA journal_mode = WAL", "PRAGMA wal_autocheckpoint = 0") else execute(c, "PRAGMA cache_size = 1")
                    val last = "INSERT INTO setting (tracker, project, key, value) VALUES ('t', 'p', 'last', 'row')"
                    if (log) execute(c, last)
                    val rows = if (log) rows(running, key) else null
                    if (!log) {
                        c.autoCommit = false
                        execute(c, last, "UPDATE work_item SET title = 'half written', description = '${"x".repeat(5000)}'")
                    }
                    // What a machine that stops leaves: the file and what is beside it, as they are while the connection is open.
                    val beside = if (log) "-wal" else "-journal"
                    for (suffix in listOf("", beside)) Files.copy(running.resolveSibling("hermes.db$suffix"), stopped.resolveSibling("hermes.db$suffix"))
                    // The proof that the journal matters: without it, the file alone does not hold the rows expected.
                    val alone = createTempDirectory("upgrade-copies-test").resolve("hermes.db").also { Files.copy(stopped, it) }
                    val seen = runCatching { rows(alone, key) }.getOrNull()
                    if (!log) c.rollback()
                    (rows ?: rows(running, key)).also { assertTrue(seen != it, "the file alone says it all") }
                }
                assertEquals(if (log) listOf("t, p, last, row") else emptyList(), expected.second.getValue("setting").filter { it.startsWith("t,") })
                open(stopped, key).close()
                assertEquals(expected, rows(copy(stopped, "hermes-v11-2026-12-29.db"), key), "log $log, encrypted ${key != null}")
                assertEquals(listOf("hermes-v11-2026-12-29.db"), copies(stopped))
            }
        }
    }

    /**
     * storage R36: when the copy cannot be written, or the file does not read whole, HERMES does not upgrade: the file
     * is as it was, byte for byte, no part of a copy stays, and the sentence says why and what to do.
     */
    @Test
    fun leavesTheFileWhenNoCopyCanBeKept() {
        for (key in listOf(null, cacheKey)) {
            val file = old(key = key)
            val backups = Files.writeString(file.resolveSibling("backups"), "a file where the folder should be")
            val before = Files.readAllBytes(file)
            val refused = assertFailsWith<NotUpgradedException> { open(file, key) }
            assertEquals(
                "The local database $file was not upgraded, as no checked copy of it could be kept in $backups first: FileAlreadyExistsException $backups. Nothing was changed in it, and the HERMES before " +
                    "this one still opens it. Free some space on the disk or make that folder writable, then start HERMES again.",
                refused.message,
            )
            assertContentEquals(before, Files.readAllBytes(file))
            // Once the folder can be written, the next start upgrades.
            Files.delete(backups)
            open(file, key).close()
            assertEquals(listOf("hermes-v11-2026-12-29.db"), copies(file))
        }

        // A page of a table that no longer reads: the rows cannot be compared, and an upgrade would not have said it.
        val damaged = old(rows = 400)
        val bytes = Files.readAllBytes(damaged)
        for (at in bytes.size / 2 until bytes.size / 2 + 4096) bytes[at] = 0x55
        Files.write(damaged, bytes)
        assertFailsWith<NotUpgradedException> { open(damaged) }
        assertContentEquals(bytes, Files.readAllBytes(damaged))
        assertEquals(emptyList(), copies(damaged))
    }

    /** storage R36: an upgrade that fails leaves its copy, and the starts that follow make no other while the file is the same. */
    @Test
    fun makesNoSecondCopyOfTheSameFile() {
        val file = old()
        // A table that a migration creates is already there: the upgrade fails each time.
        connection(file, null).use { execute(it, "CREATE TABLE product_subject_label (x INTEGER)") }
        val before = rows(file)
        for (day in listOf("2026-12-29", "2026-12-30")) assertFails { open(file, day = day) }
        assertEquals(before, rows(file))
        assertEquals(listOf("hermes-v11-2026-12-29.db"), copies(file))
        assertEquals(before, rows(copy(file, "hermes-v11-2026-12-29.db")))
    }

    /**
     * storage R36, R37: a file that holds something else gives a copy beside the one of the day, which stays as it was;
     * the 3 newest are kept, and neither these copies nor those of the learning base ever delete the others.
     */
    @Test
    fun keepsTheThreeNewestApartFromThoseOfTheBase() {
        val file = old()
        val first = rows(file)
        open(file).close()
        // The copies of a learning base, and a file that is nobody's.
        val others = listOf("learning-2026-12-01.db.gz", "learning-2026-12-29.db.gz", "notes.txt").onEach { Files.writeString(copy(file, it), "kept") }

        fun again(rows: Int, day: String) {
            Files.delete(file)
            old(rows = rows, dir = file.parent)
            open(file, day = day).close()
        }
        again(rows = 1, "2026-12-29")
        assertEquals(listOf("hermes-v11-2026-12-29-2.db", "hermes-v11-2026-12-29.db") + others, copies(file))
        assertEquals(first, rows(copy(file, "hermes-v11-2026-12-29.db")))
        again(rows = 2, "2026-12-30")
        again(rows = 4, "2026-12-31")
        assertEquals(listOf("hermes-v11-2026-12-29-2.db", "hermes-v11-2026-12-30.db", "hermes-v11-2026-12-31.db") + others, copies(file))
        // A clock that was put back never deletes the copy just made.
        again(rows = 5, "2026-01-01")
        assertEquals(listOf("hermes-v11-2026-01-01.db", "hermes-v11-2026-12-30.db", "hermes-v11-2026-12-31.db") + others, copies(file))

        val base = LearningCopies(file.resolveSibling("backups"))
        assertEquals(2, base.list().size)
        assertEquals(2, base.clear())
        assertEquals(listOf("hermes-v11-2026-01-01.db", "hermes-v11-2026-12-30.db", "hermes-v11-2026-12-31.db", "notes.txt"), copies(file))
    }

    /** storage R37: the copy to go back to is the newest of a version that this HERMES knows, and only for a file that a newer one wrote. */
    @Test
    fun findsTheCopyToGoBackTo() {
        for (key in listOf(null, cacheKey)) {
            val file = old(key = key)
            open(file, key).close()
            assertNull(LocalStore.copyBefore(file, key))
            connection(file, key).use { execute(it, "PRAGMA user_version = ${current + 1}") }
            Files.copy(file, copy(file, "hermes-v${current + 1}-2026-12-31.db"))
            assertEquals(copy(file, "hermes-v11-2026-12-29.db"), LocalStore.copyBefore(file, key))
            Files.delete(copy(file, "hermes-v11-2026-12-29.db"))
            assertNull(LocalStore.copyBefore(file, key))
        }
        val missing = createTempDirectory("upgrade-copies-test").resolve("hermes.db")
        assertNull(LocalStore.copyBefore(missing))
        assertTrue(!Files.exists(missing))
    }

    private val baseKey = installation.of(KeyUse.LEARNING)
    private val base = LearningDatabase.Schema.version

    private fun oldBase(version: Long, key: ByteArray? = null, rows: Int = 3) = old(version, key, rows, name = "learning.db", schema = LearningDatabase.Schema)

    private fun openBase(file: Path, key: ByteArray? = null, day: String = "2026-12-30") = LearningStore.open(file, key, LocalDate.parse(day))

    /**
     * machine-learning R41: a learning base of each older version, in clear then encrypted, gives one copy before its upgrade,
     * which holds each of its rows, opens with its key alone and goes back in its place; the upgraded base has them all. What a
     * snapshot, a restore or a copy opens is no base of the installation, and gives none.
     */
    @Test
    fun keepsACopyOfTheBaseBeforeItsUpgrade() {
        for (key in listOf(null, baseKey)) for (version in 1 until base) {
            val file = oldBase(version, key)
            val before = rows(file, key)
            assertTrue(before.second.size >= 4 && before.second.values.all { it.size == 3 })
            repeat(2) { openBase(file, key).close() }
            val name = "learning-v$version-2026-12-30.db"
            assertEquals(listOf(name), copies(file))
            assertEquals(before, rows(copy(file, name), key))
            if (key != null) for (other in listOf(null, cacheKey)) assertFails { rows(copy(file, name), other) }
            val after = rows(file, key)
            assertEquals(base, after.first)
            // A column that came later stands after the others.
            for ((table, held) in before.second) held.zip(after.second.getValue(table)).forEach { (was, now) -> assertTrue(now.startsWith(was), "$was\n$now") }

            // A newer HERMES upgraded it: the copy to go back to is the newest that this one knows.
            assertNull(LearningStore.copyBefore(file, key))
            connection(file, key).use { execute(it, "PRAGMA user_version = ${base + 1}") }
            assertEquals(copy(file, name), LearningStore.copyBefore(file, key))
        }
        val beside = oldBase(1)
        LearningStore.open(beside).close()
        assertEquals(emptyList(), copies(beside))
    }

    /**
     * machine-learning R41: an upgrade of the base that is interrupted loses nothing. One that fails leaves the base as it was,
     * says so, and has one copy however many times it fails; one that the machine stopped halfway, its journal beside it, starts
     * again from the rows as they were.
     */
    @Test
    fun losesNothingWhenAnUpgradeOfTheBaseStops() {
        for (key in listOf(null, baseKey)) {
            val file = oldBase(base - 1, key)
            val name = "learning-v${base - 1}-2026-12-30.db"
            val before = rows(file, key)
            // The name of the folder of the copies is taken: no copy, and no upgrade.
            val backups = Files.writeString(file.resolveSibling("backups"), "a file where the folder should be")
            val bytes = Files.readAllBytes(file)
            assertTrue("The learning base $file was not upgraded, as no checked copy of it could be kept in $backups first" in assertFailsWith<NotUpgradedException> { openBase(file, key) }.message!!)
            assertContentEquals(bytes, Files.readAllBytes(file))
            Files.delete(backups)

            // The version it says is older than its tables: what the migration adds is there already.
            openBase(file, key).close()
            connection(file, key).use { execute(it, "PRAGMA user_version = ${base - 1}") }
            Files.delete(copy(file, name))
            val held = rows(file, key)
            for (day in listOf("2026-12-30", "2026-12-31")) {
                val refused = assertFailsWith<NotUpgradedException> { openBase(file, key, day) }.message!!
                assertTrue(refused.startsWith("The learning base $file was not upgraded: ") && refused.endsWith("Nothing was changed in it, and the copy ${copy(file, name)} holds the same."), refused)
            }
            assertEquals(held, rows(file, key))
            assertEquals(listOf(name), copies(file))
            assertEquals(held, rows(copy(file, name), key))

            val running = oldBase(base - 1, key, rows = 400)
            val stopped = createTempDirectory("upgrade-copies-test").resolve("learning.db")
            val expected = connection(running, key).use { c ->
                execute(c, "PRAGMA cache_size = 1")
                c.autoCommit = false
                execute(c, "CREATE TABLE half_way (x INTEGER)", "UPDATE learning_item SET title = 'half written', description = '${"x".repeat(5000)}'", "PRAGMA user_version = $base")
                for (suffix in listOf("", "-journal")) Files.copy(running.resolveSibling("learning.db$suffix"), stopped.resolveSibling("learning.db$suffix"))
                c.rollback()
                rows(running, key)
            }
            assertEquals(base - 1 to before.second.keys, expected.first to expected.second.keys)
            openBase(stopped, key).close()
            assertEquals(expected, rows(copy(stopped, name), key))
            assertEquals(base to 400, rows(stopped, key).let { it.first to it.second.getValue("learning_item").count { row -> "half written" !in row } })
        }
    }

    /**
     * machine-learning R41: the 3 newest copies of the base are kept, apart from those of the cache, and "Forget
     * what was learned" deletes them with the automatic ones; encrypted with the installation, they open with the key of the base.
     */
    @Test
    fun keepsTheCopiesOfTheBaseApart() {
        val file = oldBase(1)
        old(dir = file.parent).let { open(it, day = "2026-12-01").close() }
        openBase(file, day = "2026-12-01").close()
        for ((index, day) in listOf("2026-12-02", "2026-12-03", "2026-12-04").withIndex()) {
            Files.delete(file)
            old(1, rows = index + 4, dir = file.parent, name = "learning.db", schema = LearningDatabase.Schema)
            openBase(file, day = day).close()
        }
        val ofTheBase = listOf("learning-v1-2026-12-02.db", "learning-v1-2026-12-03.db", "learning-v1-2026-12-04.db")
        assertEquals(listOf("hermes-v11-2026-12-01.db") + ofTheBase, copies(file))

        val before = rows(copy(file, ofTheBase.last()))
        val (protection, key) = ProtectionFile.choose("correct horse battery".toCharArray(), 1_000)
        Encrypting(file.parent).encrypt(protection, key)
        assertEquals(before, rows(copy(file, ofTheBase.last()), key.of(KeyUse.LEARNING)))
        assertEquals(12, rows(copy(file, "hermes-v11-2026-12-01.db"), key.of(KeyUse.CACHE)).second.size)

        Files.writeString(copy(file, "learning-2026-12-04.rows.gz.enc"), "an automatic copy")
        assertEquals(4, LearningCopies(file.resolveSibling("backups")).clear())
        assertEquals(listOf("hermes-v11-2026-12-01.db"), copies(file))
    }

    /**
     * encryption R7, R8, R11: a copy in clear is encrypted with the installation, with the key of the cache, and what a
     * copy that did not end left in clear is deleted; the copy opens after a change of passphrase, and an upgrade of an
     * encrypted file writes nothing in clear.
     */
    @Test
    fun followsTheEncryptionOfTheInstallation() {
        fun shows(dir: Path) = Files.walk(dir).use { all -> all.filter(Files::isRegularFile).toList() }.filter { mark in String(Files.readAllBytes(it), Charsets.ISO_8859_1) }.map { it.name }.sorted()
        val file = old()
        val before = rows(file)
        open(file).close()
        val partial = listOf("hermes-v11-2026-12-30.db.partial", "hermes-v11-2026-12-30.db.partial-journal").onEach { Files.writeString(copy(file, it), mark) }
        assertEquals((listOf("hermes-v11-2026-12-29.db", "hermes.db") + partial).sorted(), shows(file.parent))

        val (protection, key) = ProtectionFile.choose("correct horse battery".toCharArray(), 1_000)
        Encrypting(file.parent).encrypt(protection, key)
        assertEquals(emptyList(), shows(file.parent))
        assertEquals(listOf("hermes-v11-2026-12-29.db"), copies(file))
        ProtectionFile.write(file.parent, ProtectionFile.change(key, "another passphrase".toCharArray(), 1_000))
        val changed = assertNotNull(ProtectionFile.unlock(ProtectionFile.read(file.parent) as Protection.Encrypted, "another passphrase".toCharArray()))
        assertEquals(before, rows(copy(file, "hermes-v11-2026-12-29.db"), changed.of(KeyUse.CACHE)))

        val sealed = old(key = cacheKey, rows = 50)
        open(sealed, cacheKey).close()
        assertEquals(1, copies(sealed).size)
        assertEquals(emptyList(), shows(sealed.parent))
    }
}
