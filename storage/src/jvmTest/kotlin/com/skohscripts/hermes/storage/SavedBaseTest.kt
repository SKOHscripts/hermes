package com.skohscripts.hermes.storage

import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.learning.RecordedForecast
import com.skohscripts.hermes.core.learning.RecordedItem
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import java.util.zip.GZIPOutputStream
import kotlin.io.path.createTempDirectory
import kotlin.io.path.name
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SavedBaseTest {
    private val dir = createTempDirectory("saved-base-test")
    private val tracker = "https://tracker.example.org/api/v4"
    private val project = "group/app"
    private val cost = 1_000
    private val key = ProtectionFile.choose("correct horse battery".toCharArray(), cost).second
    private val filePassphrase = "a passphrase for the file"

    private fun item(number: Long, state: WorkItemState = WorkItemState.OPEN) =
        RecordedItem(number, "Item $number: marker$number", "A description with secret$number in it.", state, listOf("type::bug"), createdAt = "2026-01-05T09:00:00Z")

    private fun fill(base: LearningStore, items: Int = 40) {
        base.recordRefresh(tracker, project, (1L..items).map(::item), "2026-03-17", "2026-03-17T10:00:00Z")
        base.recordRefresh(tracker, project, (1L..items).map { item(it, if (it % 3 == 0L) WorkItemState.CLOSED else WorkItemState.OPEN) }, "2026-03-18", "2026-03-18T10:00:00Z")
        base.recordForecasts(tracker, project, listOf(RecordedForecast("1.0", "2026-03-18", "2026-04-01", "2026-04-08", null, 3, 1, "2026-04-30")))
    }

    private fun names(directory: Path) = Files.list(directory).use { all -> all.map { it.name }.sorted().toList() }

    private fun source(file: Path): () -> InputStream = { Files.newInputStream(file) }

    /** A base in the directory [name], encrypted with [baseKey] or in clear, saved to a file on request; the file and what the base held. */
    private fun saved(name: String, baseKey: ByteArray? = null, passphrase: String? = null): Pair<Path, BaseContent> {
        val folder = Files.createDirectories(dir.resolve(name))
        val file = folder.resolve("saved")
        return LearningStore.open(folder.resolve("learning.db"), baseKey).use { base ->
            fill(base)
            SavedBase.save(base.snapshot(folder.resolve("snapshot.tmp")), file, baseKey, passphrase?.toCharArray(), cost)
            file to base.content()
        }
    }

    private fun gzipped(name: String, bytes: ByteArray): Path = dir.resolve(name).also { file -> GZIPOutputStream(Files.newOutputStream(file)).use { it.write(bytes) } }

    /** A SQLite file in clear that [statements] wrote, compressed as a saved base is. */
    private fun sqlite(name: String, vararg statements: String): Path {
        val file = dir.resolve("$name.db")
        DriverManager.getConnection("jdbc:sqlite:$file").use { connection -> connection.createStatement().use { statement -> statements.forEach(statement::execute) } }
        return gzipped("$name.db.gz", Files.readAllBytes(file))
    }

    private fun refused(file: Path, problem: SavedBaseException.Problem, key: ByteArray? = null, passphrase: String? = null, copies: ByteArray? = null) {
        val target = Files.createTempDirectory(dir, "target").resolve("learning.db")
        val failure = assertFailsWith<SavedBaseException> { SavedBase.restore(source(file), target, key, passphrase?.toCharArray(), copies).close() }
        assertEquals(problem, failure.problem)
        assertEquals(emptyList(), names(target.parent), "a restore that fails leaves no file")
    }

    /**
     * machine-learning R44: the file on request of an installation in clear is a copy as the automatic ones, the
     * file of the base compressed, which carries the version of its format; restored, it gives a base that holds
     * what the saved one held, and the snapshot it was written from is deleted.
     */
    @Test
    fun aFileOnRequestRestoresTheBase() {
        val (file, content) = saved("clear")
        assertEquals(listOf("learning.db", "saved"), names(file.parent))
        assertEquals(SavedForm.COMPRESSED, SavedBase.form(source(file)))
        val target = dir.resolve("restored").also(Files::createDirectories).resolve("learning.db")
        SavedBase.restore(source(file), target).use { base ->
            assertEquals(content, base.content())
            assertEquals(40, base.items(tracker, project).size)
        }
        assertFalse(notInClear(target))
        assertEquals(40, content.items)
    }

    /**
     * machine-learning R44: what is no learning base is refused, whatever the installation is, and nothing is
     * written: bytes that are no file HERMES saves, a compressed file that is no SQLite file, and a SQLite file
     * that holds other tables, with or without the version of a learning base.
     */
    @Test
    fun refusesWhatIsNoBase() {
        val files = listOf(
            dir.resolve("noise").also { Files.write(it, ByteArray(300) { byte -> (byte * 7).toByte() }) },
            dir.resolve("empty").also { Files.write(it, ByteArray(0)) },
            gzipped("text.gz", "not a database".toByteArray()),
            sqlite("other", "CREATE TABLE other (x TEXT)", "INSERT INTO other VALUES ('a')"),
            sqlite("versioned", "CREATE TABLE other (x TEXT)", "PRAGMA user_version = 1"),
        )
        for (file in files) {
            refused(file, SavedBaseException.Problem.NOT_A_BASE)
            refused(file, SavedBaseException.Problem.NOT_A_BASE, key.of(KeyUse.LEARNING), copies = key.of(KeyUse.COPIES))
        }
    }

    /** machine-learning R44: a base that a newer HERMES saved is refused as such, in clear and encrypted, and nothing is written. */
    @Test
    fun refusesABaseOfANewerHermes() {
        val folder = Files.createDirectories(dir.resolve("newer"))
        LearningStore.open(folder.resolve("learning.db")).use(::fill)
        DriverManager.getConnection("jdbc:sqlite:${folder.resolve("learning.db")}").use { it.createStatement().use { statement -> statement.execute("PRAGMA user_version = 999") } }
        val file = gzipped("newer.db.gz", Files.readAllBytes(folder.resolve("learning.db")))
        for (baseKey in listOf(null, key.of(KeyUse.LEARNING))) {
            val target = Files.createTempDirectory(dir, "target").resolve("learning.db")
            assertFailsWith<NewerStoreException> { SavedBase.restore(source(file), target, baseKey).close() }
            assertEquals(emptyList(), names(target.parent))
        }
    }

    /**
     * encryption R13: a file in clear restored on an encrypted installation gives an encrypted base that holds what
     * the file held, and nothing of it is written in clear on the way: the directory holds the base alone, and none
     * of its files shows a text of the base.
     */
    @Test
    fun aFileInClearEntersAnEncryptedInstallationWithoutAFileInClear() {
        val (file, content) = saved("from-clear")
        val folder = Files.createDirectories(dir.resolve("encrypted-target"))
        SavedBase.restore(source(file), folder.resolve("learning.db"), key.of(KeyUse.LEARNING)).use { assertEquals(content, it.content()) }
        assertEquals(listOf("learning.db"), names(folder))
        assertTrue(notInClear(folder.resolve("learning.db")))
        assertFalse("marker7" in String(Files.readAllBytes(folder.resolve("learning.db")), Charsets.ISO_8859_1))
        LearningStore.open(folder.resolve("learning.db"), key.of(KeyUse.LEARNING)).use { assertEquals(40, it.items(tracker, project).size) }
    }

    /**
     * encryption R13: the file on request of an encrypted installation is the rows of the base, compressed then
     * encrypted under the passphrase of the file; it restores on an installation in clear and on another encrypted
     * one, with that passphrase alone, and another passphrase, or none, opens nothing.
     */
    @Test
    fun theFileOfAnEncryptedInstallationRestoresWithItsPassphrase() {
        val (file, content) = saved("from-encrypted", key.of(KeyUse.LEARNING), filePassphrase)
        assertEquals(SavedForm.PASSPHRASE, SavedBase.form(source(file)))
        assertFalse("marker7" in String(Files.readAllBytes(file), Charsets.ISO_8859_1))
        assertEquals(listOf("learning.db", "saved"), names(file.parent))

        val clear = Files.createDirectories(dir.resolve("to-clear")).resolve("learning.db")
        SavedBase.restore(source(file), clear, passphrase = filePassphrase.toCharArray()).use { assertEquals(content, it.content()) }
        assertFalse(notInClear(clear))
        val other = ProtectionFile.choose("the passphrase of elsewhere".toCharArray(), cost).second
        val encrypted = Files.createDirectories(dir.resolve("to-encrypted")).resolve("learning.db")
        SavedBase.restore(source(file), encrypted, other.of(KeyUse.LEARNING), filePassphrase.toCharArray(), other.of(KeyUse.COPIES)).use { assertEquals(content, it.content()) }
        assertTrue(notInClear(encrypted))

        refused(file, SavedBaseException.Problem.WRONG_PASSPHRASE, passphrase = "another passphrase")
        refused(file, SavedBaseException.Problem.WRONG_PASSPHRASE)
        // The passphrase of the installation that wrote the file is not the one of the file.
        refused(file, SavedBaseException.Problem.WRONG_PASSPHRASE, key.of(KeyUse.LEARNING), "correct horse battery", key.of(KeyUse.COPIES))
    }

    /**
     * machine-learning R44: an automatic copy restores as a file does: the compressed base of an installation in
     * clear, and the encrypted rows of an encrypted one, which open with the key of that installation and of no
     * other.
     */
    @Test
    fun anAutomaticCopyRestores() {
        val clearCopies = LearningCopies(dir.resolve("clear-backups"))
        val keys = CopyKeys(key.of(KeyUse.LEARNING), key.of(KeyUse.COPIES))
        val sealedCopies = LearningCopies(dir.resolve("sealed-backups"), keys)
        lateinit var content: BaseContent
        lateinit var clearCopy: BaseCopy
        lateinit var sealedCopy: BaseCopy
        LearningStore.open(dir.resolve("clear.db")).use { base ->
            fill(base)
            content = base.content()
            clearCopy = clearCopies.write("2026-03-18", base.snapshot(clearCopies.snapshotFile("2026-03-18")))
        }
        LearningStore.open(dir.resolve("sealed.db"), keys.base).use { base ->
            fill(base)
            sealedCopy = sealedCopies.write("2026-03-18", base.snapshot(sealedCopies.snapshotFile("2026-03-18")))
        }
        assertEquals(SavedForm.COMPRESSED, SavedBase.form(source(clearCopy.file)))
        assertEquals(SavedForm.INSTALLATION, SavedBase.form(source(sealedCopy.file)))
        clearCopies.restore(clearCopy, Files.createDirectories(dir.resolve("a")).resolve("learning.db")).use { assertEquals(content, it.content()) }
        val restored = Files.createDirectories(dir.resolve("b")).resolve("learning.db")
        sealedCopies.restore(sealedCopy, restored).use { assertEquals(content, it.content()) }
        assertTrue(notInClear(restored))

        val other = ProtectionFile.choose("the passphrase of elsewhere".toCharArray(), cost).second
        refused(sealedCopy.file, SavedBaseException.Problem.ANOTHER_INSTALLATION, other.of(KeyUse.LEARNING), copies = other.of(KeyUse.COPIES))
        refused(sealedCopy.file, SavedBaseException.Problem.ANOTHER_INSTALLATION)
    }

    /**
     * machine-learning R44: a base that a restore replaced is one more copy of its day and never takes the place of
     * one: the first copy of a day bears the day, the others a number from 2, in clear and encrypted alike; all of
     * them leave with their day, and what a copy or a file on request left unfinished is deleted on its own.
     */
    @Test
    fun aDayKeepsSeveralCopies() {
        for (keys in listOf(null, CopyKeys(key.of(KeyUse.LEARNING), key.of(KeyUse.COPIES)))) {
            val folder = Files.createTempDirectory(dir, "several")
            val copies = LearningCopies(folder.resolve("backups"), keys)
            LearningStore.open(folder.resolve("learning.db"), keys?.base).use { base ->
                fill(base, items = 3)
                fun copy(day: String, beside: Boolean) = copies.write(day, base.snapshot(copies.snapshotFile(day)), beside)
                // Beside nothing, a copy is the first of its day.
                assertEquals("2026-03-17", copy("2026-03-17", beside = true).id)
                val first = copy("2026-03-18", beside = false)
                val bytes = Files.readAllBytes(first.file)
                assertEquals(listOf("2026-03-18-2", "2026-03-18-3"), listOf(copy("2026-03-18", beside = true), copy("2026-03-18", beside = true)).map { it.id })
                assertTrue(bytes.contentEquals(Files.readAllBytes(first.file)))
            }
            assertEquals(listOf("2026-03-17", "2026-03-18", "2026-03-18-2", "2026-03-18-3"), copies.list().map { it.id })
            assertEquals(listOf(1, 1, 2, 3), copies.list().map { it.number })
            val end = if (keys == null) ".db.gz" else ".rows.gz.enc"
            assertEquals(listOf("learning-2026-03-17$end", "learning-2026-03-18-2$end", "learning-2026-03-18-3$end", "learning-2026-03-18$end"), names(folder.resolve("backups")))
            copies.restore(copies.list().last(), folder.resolve("restored.db")).use { assertEquals(3L, it.content().items) }

            // A name that is no copy stays, and is not listed: a number below 2, and a file of someone else.
            val others = listOf("learning-2026-03-18-1$end", "learning-2026-03-18-0$end", "notes.txt")
            val left = listOf("learning-2026-03-18-2$end.partial", "learning-2026-03-18.db.tmp", "learning-save-0a1b2c3d4e5f6071.db.tmp", "learning-save-0a1b2c3d4e5f6071.partial")
            (others + left).forEach { Files.writeString(folder.resolve("backups").resolve(it), "left") }
            copies.tidy()
            assertEquals(4, copies.list().size)
            assertEquals((others + copies.list().map { it.file.name }).sorted(), names(folder.resolve("backups")))
            assertEquals(listOf("2026-03-18"), copies.prune(setOf("2026-03-17")))
            assertEquals(listOf("2026-03-17"), copies.list().map { it.id })
        }
    }

    /**
     * machine-learning R44: a saved base is not decompressed beyond a bound: a few kilobytes that decompress into
     * far more are refused as too large, and what stays under the bound is read whole.
     */
    @Test
    fun refusesWhatDecompressesBeyondItsBound() {
        val zeros = gzipped("zeros.gz", ByteArray(100_000))
        assertTrue(Files.size(zeros) < 1_000)
        assertEquals(100_000, SavedBase.unzip(Files.newInputStream(zeros), limit = 100_000).use { it.readAllBytes().size })
        val failure = assertFailsWith<SavedBaseException> { SavedBase.unzip(Files.newInputStream(zeros), limit = 99_999).use { it.readAllBytes() } }
        assertEquals(SavedBaseException.Problem.TOO_LARGE, failure.problem)
    }
}
