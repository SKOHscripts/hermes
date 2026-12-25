package com.skohscripts.hermes.storage

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.learning.RecordedItem
import java.nio.file.Files
import java.nio.file.Path
import java.util.HexFormat
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger
import kotlin.io.path.createTempDirectory
import kotlin.io.path.name
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EncryptedStoreTest {
    private val dir = createTempDirectory("encrypted-store-test")
    private val tracker = "https://tracker.example.org/api/v4"
    private val project = "group/app"
    private val key = ProtectionFile.choose("correct horse battery".toCharArray(), 1_000).second
    private val copies = LearningCopies(dir.resolve("backups"), CopyKeys(key.of(KeyUse.LEARNING), key.of(KeyUse.COPIES)))

    // A text that no file may show: each store is given it as a title and as a description.
    private val mark = "Zanzibar-7731"

    private fun write(directory: Path, key: InstallationKey?, also: (LearningStore) -> Unit = {}) {
        LocalStore.open(directory.resolve("hermes.db"), key = key?.of(KeyUse.CACHE)).use { store ->
            store.replaceProjectCache(tracker, project, (1L..40L).map { WorkItem(it, "$mark title $it", WorkItemState.OPEN, "https://tracker.example.org/$it", description = "$mark text $it") }, emptyList())
            store.saveDescriptionBackup(tracker, project, "1", "$mark before")
        }
        LearningStore.open(directory.resolve("learning.db"), key?.of(KeyUse.LEARNING)).use { base ->
            base.recordRefresh(tracker, project, (1L..40L).map { RecordedItem(it, "$mark title $it", "$mark text $it", WorkItemState.OPEN, listOf("type::bug"), createdAt = "2026-01-05T09:00:00Z") }, "2026-03-17", "2026-03-17T10:00:00Z")
            also(base)
        }
    }

    private fun shows(directory: Path): List<String> = Files.walk(directory).use { all -> all.filter(Files::isRegularFile).toList() }
        .filter { file -> String(Files.readAllBytes(file), Charsets.ISO_8859_1).contains(mark) }.map { it.name }

    /**
     * encryption R7: on an encrypted installation, no file of the data directory shows a text written through
     * HERMES: neither the cache, nor the learning base, nor the snapshot of a copy and the copy itself, nor what
     * SQLite keeps beside a store while a write runs. The same content in clear shows it, which proves the search.
     */
    @Test
    fun noTextIsReadableInAnyFile() {
        val clear = createTempDirectory("clear-store-test")
        write(clear, null)
        assertEquals(listOf("hermes.db", "learning.db"), shows(clear).sorted())

        write(dir, key) { base ->
            val snapshot = base.snapshot(copies.snapshotFile("2026-03-17"))
            assertEquals(emptyList(), shows(dir), "with the snapshot of a copy")
            assertEquals("learning-2026-03-17.rows.gz.enc", copies.write("2026-03-17", snapshot).file.name)
        }
        assertEquals(emptyList(), shows(dir))
        assertEquals(listOf("hermes.db", "learning-2026-03-17.rows.gz.enc", "learning.db"), Files.walk(dir).use { all -> all.filter(Files::isRegularFile).map { it.name }.sorted().toList() })

        // A write that has not ended: SQLite keeps the pages it replaces in a journal beside the store.
        val file = dir.resolve("hermes.db")
        connection(file, key.of(KeyUse.CACHE)).use { open ->
            open.autoCommit = false
            open.createStatement().use { it.executeUpdate("UPDATE work_item SET title = title || ' again'") }
            assertTrue(Files.exists(dir.resolve("hermes.db-journal")), "a journal is kept while the write runs")
            assertEquals(emptyList(), shows(dir), "with the journal of a write")
            open.rollback()
        }
    }

    /** encryption R7: a store opens with its key, and only so: a file in clear is refused with a key, an encrypted one without its key or with another. */
    @Test
    fun opensOnlyWithItsKey() {
        val clear = createTempDirectory("clear-store-test")
        write(clear, null)
        write(dir, key)
        val other = ProtectionFile.choose("another passphrase".toCharArray(), 1_000).second
        assertFalse(notInClear(clear.resolve("hermes.db")))
        assertTrue(notInClear(dir.resolve("hermes.db")) && notInClear(dir.resolve("learning.db")))
        assertFalse(notInClear(dir.resolve("missing.db")) || notInClear(Files.createFile(dir.resolve("empty.db"))))

        for ((file, given) in listOf(clear.resolve("hermes.db") to key.of(KeyUse.CACHE), dir.resolve("hermes.db") to null, dir.resolve("hermes.db") to other.of(KeyUse.CACHE), dir.resolve("hermes.db") to key.of(KeyUse.LEARNING))) {
            val refused = assertFails { LocalStore.open(file, key = given).close() }
            assertTrue("file is not a database" in refused.message.orEmpty(), refused.message)
        }
        assertFails { LearningStore.open(dir.resolve("learning.db")).close() }
        assertFails { LearningStore.open(clear.resolve("learning.db"), key.of(KeyUse.LEARNING)).close() }
        LocalStore.open(dir.resolve("hermes.db"), key = key.of(KeyUse.CACHE)).use { assertEquals(40, it.workItems(tracker, project).size) }
        LearningStore.open(dir.resolve("learning.db"), key.of(KeyUse.LEARNING)).use { assertEquals(40, it.content().items) }
    }

    /**
     * encryption R7: an encrypted file that was changed outside HERMES is refused when it is read, not read wrong:
     * one byte of a store, one byte of a copy, and a copy cut short.
     */
    @Test
    fun refusesAFileChangedOutside() {
        lateinit var copy: BaseCopy
        write(dir, key) { base -> copy = copies.write("2026-03-17", base.snapshot(copies.snapshotFile("2026-03-17"))) }
        fun flip(file: Path, at: Int) = Files.write(file, Files.readAllBytes(file).also { it[at] = (it[at].toInt() xor 0x01).toByte() })

        // One byte of each page after the first: whichever page a read needs, it is one that was changed.
        val store = dir.resolve("hermes.db")
        for (page in 1 until (Files.size(store) / 4096).toInt()) flip(store, page * 4096 + 100)
        val refused = assertFails { LocalStore.open(store, key = key.of(KeyUse.CACHE)).use { it.workItems(tracker, project).size } }
        assertTrue("SQLITE_CORRUPT" in refused.message.orEmpty() || "malformed" in refused.message.orEmpty(), refused.message)
        // The learning base is read whole when it opens (machine-learning R43): one byte is enough.
        val base = dir.resolve("learning.db")
        flip(base, Files.size(base).toInt() - 2000)
        assertFails { LearningStore.open(base, key.of(KeyUse.LEARNING)).close() }

        assertEquals(40L, copies.rows(copy).use { Rows.read(it).rows["learning_item"] })
        val whole = Files.readAllBytes(copy.file)
        flip(copy.file, whole.size / 2)
        assertFailsWith<SealedException> { copies.rows(copy).use { Rows.read(it) } }
        Files.write(copy.file, whole.copyOf(whole.size - 20))
        assertFailsWith<SealedException> { copies.rows(copy).use { Rows.read(it) } }
        Files.write(copy.file, whole + 0)
        assertFailsWith<SealedException> { copies.rows(copy).use { Rows.read(it) } }
        Files.write(copy.file, "not a copy".toByteArray())
        assertFailsWith<SealedException> { copies.rows(copy).use { Rows.read(it) } }
        // The key of another use is not the key of the copies.
        Files.write(copy.file, whole)
        assertFailsWith<SealedException> { LearningCopies(dir.resolve("backups"), CopyKeys(key.of(KeyUse.LEARNING), key.of(KeyUse.CACHE))).rows(copy).use { Rows.read(it) } }
    }

    /**
     * encryption R6: the most verbose logging shows no key. The driver writes the statement that gives a store its
     * key at its finest level, which is shown first to prove the search; HERMES holds its loggers at warnings.
     */
    @Test
    fun logsNoKey() {
        val said = mutableListOf<String>()
        val handler = object : Handler() {
            override fun publish(record: LogRecord) {
                said += record.message.orEmpty()
            }

            override fun flush() = Unit

            override fun close() = Unit
        }.apply { level = Level.ALL }
        val root = Logger.getLogger("")
        val driver = Logger.getLogger("org.sqlite")
        val cache = key.of(KeyUse.CACHE)
        val hex = HexFormat.of().formatHex(cache)
        root.addHandler(handler)
        try {
            // What the driver says when nothing holds it.
            storeProperties(cache)
            driver.level = Level.ALL
            connection(dir.resolve("loud.db"), cache).use { it.createStatement().use { s -> s.execute("CREATE TABLE t (x)") } }
            driver.level = Level.ALL
            java.sql.DriverManager.getConnection("jdbc:sqlite:${dir.resolve("loud.db")}", org.sqlite.mc.SQLiteMCChacha20Config.getDefault().withRawUnsaltedKey(cache).build().toProperties()).use { }
            assertTrue(said.any { hex in it.lowercase() }, "the driver no longer writes its key: the hold of its loggers may go")

            said.clear()
            write(dir, key)
            LocalStore.open(dir.resolve("hermes.db"), key = cache).use { it.workItems(tracker, project) }
            assertEquals(emptyList(), said.filter { hex in it.lowercase() || "pragma key" in it.lowercase() || "rekey" in it.lowercase() })
            assertEquals(Level.WARNING, driver.level)
        } finally {
            root.removeHandler(handler)
            driver.level = Level.WARNING
        }
    }
}
