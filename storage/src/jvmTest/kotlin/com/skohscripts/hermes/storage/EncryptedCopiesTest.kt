package com.skohscripts.hermes.storage

import com.skohscripts.hermes.core.HumanComment
import com.skohscripts.hermes.core.RecentComments
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.learning.AdjustedVectors
import com.skohscripts.hermes.core.learning.RecordedForecast
import com.skohscripts.hermes.core.learning.RecordedItem
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.io.path.createTempDirectory
import kotlin.io.path.name
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EncryptedCopiesTest {
    private val dir = createTempDirectory("encrypted-copies-test")
    private val tracker = "https://tracker.example.org/api/v4"
    private val project = "group/app"
    private val passphrase = "correct horse battery"
    private val cost = 1_000

    private fun keys(key: InstallationKey) = CopyKeys(key.of(KeyUse.LEARNING), key.of(KeyUse.COPIES))

    // Texts that differ from one work item to the next, as real ones do, so that the sizes compared mean something.
    private fun item(number: Long, state: WorkItemState = WorkItemState.OPEN) = RecordedItem(
        number, "Item $number: ${"word$number ".repeat(6)}", (1..30).joinToString(" ") { "text${number * 31 + it}" }, state, listOf("type::bug", "team::${number % 5}"),
        createdAt = "2026-01-05T09:00:00Z",
    )

    private fun fill(base: LearningStore, items: Int = 300) {
        base.recordRefresh(tracker, project, (1L..items).map(::item), "2026-03-17", "2026-03-17T10:00:00Z")
        base.recordRefresh(tracker, project, (1L..items).map { item(it, if (it % 3 == 0L) WorkItemState.CLOSED else WorkItemState.OPEN) }, "2026-03-18", "2026-03-18T10:00:00Z")
        base.recordForecasts(tracker, project, listOf(RecordedForecast("1.0", "2026-03-18", "2026-04-01", "2026-04-08", null, 3, 1, "2026-04-30")))
        base.recordPrediction(tracker, project, "ML5", "1.0", "2026-03-18", "{}")
        val comment = HumanComment("Ana Example", "A comment that a person wrote", "2026-03-17T09:00:00Z")
        base.recordComments(tracker, project, mapOf(1L to RecentComments(listOf(comment))), "2026-03-18")
    }

    private fun names(directory: Path) = Files.list(directory).use { all -> all.map { it.name }.sorted().toList() }

    /**
     * encryption R12: the automatic copy of an encrypted installation is compressed, then encrypted with the key of
     * the installation; it reads back as the rows of the base, shows none of its texts, leaves nothing beside it,
     * and is no larger than the compressed copy of the same base in clear, within 5 %. What was learned from the texts
     * is not in it (machine-learning R60).
     */
    @Test
    fun aCopyIsCompressedThenEncrypted() {
        val key = ProtectionFile.choose(passphrase.toCharArray(), cost).second
        val copies = LearningCopies(dir.resolve("backups"), keys(key))
        val clearCopies = LearningCopies(dir.resolve("clear-backups"))
        lateinit var copy: BaseCopy
        lateinit var content: BaseContent
        LearningStore.open(dir.resolve("learning.db"), key.of(KeyUse.LEARNING)).use { base ->
            fill(base)
            base.saveTexts("https://tracker.example.org/api/v4", "group/app", KeptTexts("2026-03-18", AdjustedVectors(longArrayOf(1), ByteArray(256), 1f), "{}"))
            content = base.content()
            copy = copies.write("2026-03-18", base.snapshot(copies.snapshotFile("2026-03-18")))
        }
        val clear = LearningStore.open(dir.resolve("clear.db")).use { base ->
            fill(base)
            clearCopies.write("2026-03-18", base.snapshot(clearCopies.snapshotFile("2026-03-18")))
        }
        assertEquals("learning-2026-03-18.rows.gz.enc", copy.file.name)
        assertTrue(copies.sealed(copy))
        assertFalse(clearCopies.sealed(clear))
        assertEquals(listOf(copy), copies.list())
        assertEquals(listOf("learning-2026-03-18.rows.gz.enc"), names(dir.resolve("backups")), "nothing is left beside the copy")
        assertFalse("word7 " in String(Files.readAllBytes(copy.file), Charsets.ISO_8859_1))
        assertTrue(copy.bytes <= clear.bytes * 1.05, "the encrypted copy has ${copy.bytes} bytes, and the compressed one in clear ${clear.bytes}")

        val read = copies.rows(copy).use { Rows.read(it) }
        assertEquals(5L, read.version)
        assertEquals(
            mapOf("learning_comment" to 1L, "learning_event" to content.events, "learning_forecast" to content.forecasts, "learning_item" to content.items, "learning_mention" to 0L, "learning_prediction" to 1L, "learning_texts" to 0L, "learning_training" to 0L),
            read.rows - "learning_meta",
        )
        assertEquals(1L, content.comments)

        // A second copy of the day replaces the first, and the copies of the other days stay; forgetting deletes them all.
        LearningStore.open(dir.resolve("learning.db"), key.of(KeyUse.LEARNING)).use { base ->
            copies.write("2026-03-17", base.snapshot(copies.snapshotFile("2026-03-17")))
            copies.write("2026-03-18", base.snapshot(copies.snapshotFile("2026-03-18")))
        }
        assertEquals(listOf("2026-03-17", "2026-03-18"), copies.list().map { it.day })
        Files.write(dir.resolve("backups/learning-2026-03-19.rows.gz.enc.partial"), ByteArray(3))
        assertEquals(listOf("2026-03-17"), copies.prune(setOf("2026-03-18")))
        assertEquals(1, copies.clear())
        assertEquals(emptyList(), names(dir.resolve("backups")))
    }

    /**
     * encryption R12: a data directory copied whole to another machine opens there with the passphrase: its key
     * file gives the key, which opens the base and its copies; a copy gives the base back, row for row.
     */
    @Test
    fun aDirectoryCopiedWholeOpensElsewhere() {
        val (protection, key) = ProtectionFile.choose(passphrase.toCharArray(), cost)
        ProtectionFile.write(dir, protection)
        val copies = LearningCopies(dir.resolve("backups"), keys(key))
        LearningStore.open(dir.resolve("learning.db"), key.of(KeyUse.LEARNING)).use { base ->
            fill(base, 20)
            copies.write("2026-03-18", base.snapshot(copies.snapshotFile("2026-03-18")))
        }

        val elsewhere = createTempDirectory("elsewhere")
        Files.walk(dir).use { all -> all.forEach { file -> elsewhere.resolve(dir.relativize(file).toString()).let { if (Files.isDirectory(file)) Files.createDirectories(it) else Files.copy(file, it) } } }
        assertNull(ProtectionFile.unlock(ProtectionFile.read(elsewhere) as Protection.Encrypted, "not the passphrase".toCharArray()))
        val there = assertNotNull(ProtectionFile.unlock(ProtectionFile.read(elsewhere) as Protection.Encrypted, passphrase.toCharArray()))
        val copiesThere = LearningCopies(elsewhere.resolve("backups"), keys(there))
        LearningStore.open(elsewhere.resolve("learning.db"), there.of(KeyUse.LEARNING)).use { base ->
            val copy = copiesThere.list().single()
            LearningStore.fromRows(elsewhere.resolve("restored.db"), copiesThere.rows(copy), there.of(KeyUse.LEARNING)).use { restored ->
                assertEquals(base.content(), restored.content())
                assertEquals(base.items(tracker, project), restored.items(tracker, project))
                assertEquals(base.events(tracker, project), restored.events(tracker, project))
                assertEquals(base.forecasts(tracker, project), restored.forecasts(tracker, project))
            }
            assertTrue(notInClear(elsewhere.resolve("restored.db")))
        }
    }

    /**
     * encryption R13: a base written to a file under a passphrase of its own opens on another installation with that
     * passphrase alone, whose salt and cost the file carries; another passphrase opens nothing, and the file shows
     * none of the texts. The rows give back a base in clear or an encrypted one, as the installation is.
     */
    @Test
    fun theFileOnRequestOpensWithItsOwnPassphrase() {
        val key = ProtectionFile.choose(passphrase.toCharArray(), cost).second
        val file = dir.resolve("hermes-learning-2026-03-18.rows.gz.enc")
        lateinit var content: BaseContent
        LearningStore.open(dir.resolve("learning.db"), key.of(KeyUse.LEARNING)).use { base ->
            fill(base, 20)
            content = base.content()
            GZIPOutputStream(Sealed.output(Files.newOutputStream(file), "a passphrase for the file".toCharArray(), cost)).use(base::writeRows)
        }
        assertFalse("word7 " in String(Files.readAllBytes(file), Charsets.ISO_8859_1))

        fun rows(passphrase: String) = Files.newInputStream(file).let { input ->
            val head = Sealed.head(input)
            assertEquals(cost, head.cost)
            assertEquals(16, head.salt?.size)
            GZIPInputStream(Sealed.input(input, head, passphrase.toCharArray()))
        }
        assertFailsWith<SealedException> { rows(passphrase).use { Rows.read(it) } }
        val elsewhere = createTempDirectory("elsewhere")
        LearningStore.fromRows(elsewhere.resolve("learning.db"), rows("a passphrase for the file")).use { assertEquals(content, it.content()) }
        assertFalse(notInClear(elsewhere.resolve("learning.db")), "an installation in clear gets a base in clear")
        val other = ProtectionFile.choose("the passphrase of elsewhere".toCharArray(), cost).second.of(KeyUse.LEARNING)
        LearningStore.fromRows(elsewhere.resolve("encrypted.db"), rows("a passphrase for the file"), other).use { assertEquals(content, it.content()) }
        assertTrue(notInClear(elsewhere.resolve("encrypted.db")))

        // A file sealed with a key of an installation carries no salt, and no passphrase opens it.
        val sealed = ByteArrayOutputStream().also { Sealed.output(it, key.of(KeyUse.COPIES)).use { out -> out.write(1) } }.toByteArray()
        val head = Sealed.head(ByteArrayInputStream(sealed))
        assertNull(head.salt)
        assertFailsWith<SealedException> { Sealed.input(ByteArrayInputStream(sealed), head, passphrase.toCharArray()) }
    }

    /**
     * encryption R13: rows that name a table or a column the base does not have, or a base that a newer HERMES
     * saved, write no base: the names of a file enter no statement, and no file is left.
     */
    @Test
    fun refusesRowsThatAreNotThoseOfABase() {
        fun rows(table: String, column: String, version: Long = 1): ByteArray = ByteArrayOutputStream().also { bytes ->
            java.io.DataOutputStream(bytes).run {
                write("HERMES rows\n".toByteArray())
                writeInt(1)
                writeLong(version)
                writeByte(1)
                writeUTF(table)
                writeInt(1)
                writeUTF(column)
                writeByte(0)
                writeLong(0)
                writeByte(0)
            }
        }.toByteArray()
        val target = dir.resolve("refused.db")
        LearningStore.fromRows(target, ByteArrayInputStream(rows("learning_meta", "key"))).close()
        Files.delete(target)
        for ((bytes, said) in listOf(
            rows("other_table", "key") to "not the content of a learning base",
            rows("learning_meta", "other_column") to "not the content of a learning base",
            rows("learning_meta\"; DROP TABLE learning_item; --", "key") to "do not read as they were written",
            rows("learning_meta", "key", version = 0) to "not the content of a learning base",
            "not rows at all".toByteArray() to "not the content of a store",
            rows("learning_meta", "key").let { it.copyOf(it.size - 4) } to "cut short",
        )) {
            val refused = assertFailsWith<RowsException> { LearningStore.fromRows(target, ByteArrayInputStream(bytes)) }
            assertTrue(said in refused.message!!, refused.message)
            assertFalse(Files.exists(target), "a refused file leaves no base")
        }
        val newer = assertFailsWith<NewerStoreException> { LearningStore.fromRows(target, ByteArrayInputStream(rows("learning_meta", "key", version = 99))) }
        assertTrue("saved by a newer HERMES" in newer.message!!, newer.message)
        assertEquals(listOf<String>(), names(dir).filter { it.startsWith("refused") })
    }
}
