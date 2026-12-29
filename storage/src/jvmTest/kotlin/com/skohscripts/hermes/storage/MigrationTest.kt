package com.skohscripts.hermes.storage

import com.skohscripts.hermes.core.WorkItem
import com.skohscripts.hermes.core.WorkItemState
import com.skohscripts.hermes.core.forecast.BurnPoint
import com.skohscripts.hermes.core.learning.RecordedItem
import com.skohscripts.hermes.core.product.Account
import com.skohscripts.hermes.core.product.AnsweredAccounts
import com.skohscripts.hermes.core.product.AnsweredPair
import com.skohscripts.hermes.core.product.ItemAddress
import com.skohscripts.hermes.core.product.PartKind
import com.skohscripts.hermes.core.product.Said
import com.skohscripts.hermes.core.product.ProductRelease
import com.skohscripts.hermes.core.product.ReleasePart
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.datetime.LocalDate
import kotlin.io.path.createTempDirectory
import kotlin.io.path.name
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class MigrationTest {
    private val tracker = "https://tracker.example.org/api/v4"
    private val project = "group/app"
    private val passphrase = "correct horse battery"
    private val mark = "Zanzibar-7731"
    private val release = ProductRelease(1, "$mark 2.0", listOf(ReleasePart(tracker, project, PartKind.MILESTONE, 11, "$mark 2.0")), "2026-04-01")
    private val answer = AnsweredPair(ItemAddress(tracker, project, 7), ItemAddress(tracker, "group/lib", 3), Said.REFUSED, "2026-03-17")
    private val person = AnsweredAccounts(Account(tracker, "$mark-ana"), Account("https://other.example.org/api/v4", "ana"), same = true, "2026-03-17")
    private val counted = BurnPoint(LocalDate(2026, 3, 17), 1, 0)

    /**
     * An installation in clear, as an earlier HERMES left it: a cache, a learning base, its copies of two days, of
     * which the second has one more that a restore left, and a base set aside with its journal.
     */
    private fun inClear(): Path {
        val dir = createTempDirectory("migration-test")
        LocalStore.open(dir.resolve("hermes.db")).use { store ->
            store.replaceProjectCache(tracker, project, (1L..30L).map { WorkItem(it, "$mark title $it", WorkItemState.OPEN, "https://tracker.example.org/$it", description = "$mark text $it") }, emptyList())
            store.saveSetting("", "", "kept", "yes")
            store.saveSubjectLabels(tracker, project, mapOf("theme:$mark" to "search", "theme:docs" to ""))
            val id = store.saveProductRelease(release.copy(id = 0))
            store.recordRelease(id, counted, mapOf((tracker to project) to listOf(7L)))
            store.answerProposals(listOf(answer))
            store.answerPerson(person)
        }
        val copies = LearningCopies(dir.resolve("backups"))
        LearningStore.open(dir.resolve("learning.db")).use { base ->
            for (day in listOf("2026-03-17", "2026-03-18")) {
                base.recordRefresh(tracker, project, (1L..30L).map { RecordedItem(it, "$mark title $it on $day", "$mark text", WorkItemState.OPEN, emptyList()) }, day, "${day}T10:00:00Z")
                copies.write(day, base.snapshot(copies.snapshotFile(day)))
            }
            copies.write("2026-03-18", base.snapshot(copies.snapshotFile("2026-03-18")), beside = true)
        }
        Files.writeString(dir.resolve("learning-damaged-2026-03-01.db"), "$mark in a base that no longer opens ".repeat(40))
        Files.writeString(dir.resolve("learning-damaged-2026-03-01.db-journal"), "$mark in its journal")
        Files.writeString(dir.resolve("roles.json"), "{}")
        return dir
    }

    private fun names(dir: Path): List<String> = Files.walk(dir).use { all -> all.filter(Files::isRegularFile).map { dir.relativize(it).toString() }.sorted().toList() }

    private fun shows(dir: Path): List<String> = Files.walk(dir).use { all -> all.filter(Files::isRegularFile).toList() }
        .filter { String(Files.readAllBytes(it), Charsets.ISO_8859_1).contains(mark) }.map { it.name }.sorted()

    private val encrypted = listOf(
        "backups/learning-2026-03-17.rows.gz.enc", "backups/learning-2026-03-18-2.rows.gz.enc", "backups/learning-2026-03-18.rows.gz.enc", "hermes.db",
        "learning-damaged-2026-03-01.db-journal.enc",
        "learning-damaged-2026-03-01.db.enc", "learning.db", "protection.json", "roles.json",
    )

    private fun assertHoldsEverything(dir: Path, key: InstallationKey) {
        LocalStore.open(dir.resolve("hermes.db"), key = key.of(KeyUse.CACHE)).use { store ->
            assertEquals((1L..30L).map { "$mark title $it" }, store.workItems(tracker, project).map { it.title })
            assertEquals("yes", store.setting("", "", "kept"))
            assertEquals(mapOf("theme:$mark" to "search", "theme:docs" to ""), store.subjectLabels(tracker, project))
            assertEquals(listOf(release), store.productReleases())
            assertEquals(listOf(answer), store.proposalAnswers())
            assertEquals(listOf(person), store.personAnswers())
            assertEquals(listOf(counted), store.releaseDays(release.id))
            assertEquals(mapOf(7L to counted.date), store.releaseEntries(release.id, tracker, project))
        }
        LearningStore.open(dir.resolve("learning.db"), key.of(KeyUse.LEARNING)).use { base ->
            assertEquals(30, base.content().items)
            assertEquals("$mark title 7 on 2026-03-18", base.items(tracker, project).single { it.number == 7L }.title)
        }
        val copies = LearningCopies(dir.resolve("backups"), CopyKeys(key.of(KeyUse.LEARNING), key.of(KeyUse.COPIES)))
        assertEquals(listOf("2026-03-17", "2026-03-18", "2026-03-18-2"), copies.list().map { it.id })
        for (copy in copies.list()) {
            LearningStore.fromRows(dir.resolve("read.db"), copies.rows(copy), key.of(KeyUse.LEARNING)).use { read ->
                assertEquals("$mark title 7 on ${copy.day}", read.items(tracker, project).single { it.number == 7L }.title)
            }
            Files.delete(dir.resolve("read.db"))
        }
        val aside = dir.resolve("learning-damaged-2026-03-01.db.enc")
        assertContentEquals("$mark in a base that no longer opens ".repeat(40).toByteArray(), Files.newInputStream(aside).use { Sealed.input(it, Sealed.head(it), key.of(KeyUse.COPIES)).readAllBytes() })
    }

    /**
     * encryption R8: every file in clear that holds what a tracker gave is encrypted, checked, and takes the place of
     * the one in clear: the cache, the learning base, each automatic copy, and a base set aside with what SQLite
     * left beside it. The key file is written last; what is not a tracker's stays as it is, and no file shows a text
     * any more.
     */
    @Test
    fun encryptsAnInstallationInClear() {
        val dir = inClear()
        assertEquals(listOf("hermes.db", "learning-damaged-2026-03-01.db", "learning-damaged-2026-03-01.db-journal", "learning.db"), shows(dir))
        val (protection, key) = ProtectionFile.choose(passphrase.toCharArray(), 1_000)
        Encrypting(dir).encrypt(protection, key)

        assertEquals(encrypted, names(dir))
        assertEquals(emptyList(), shows(dir))
        assertEquals("{}", Files.readString(dir.resolve("roles.json")))
        val unlocked = assertNotNull(ProtectionFile.unlock(assertIs<Protection.Encrypted>(ProtectionFile.read(dir)), passphrase.toCharArray()))
        assertHoldsEverything(dir, unlocked)
        // An installation that is decided is not encrypted again.
        assertFailsWith<IllegalStateException> { Encrypting(dir).encrypt(protection, key) }

        // An empty directory, and one whose stores were never written to: there is nothing to encrypt, and the key file is written.
        val empty = createTempDirectory("migration-test")
        Files.createFile(empty.resolve("hermes.db"))
        Encrypting(empty).encrypt(protection, key)
        assertEquals(listOf("hermes.db", "protection.json"), names(empty))
        LocalStore.open(empty.resolve("hermes.db"), key = key.of(KeyUse.CACHE)).use { it.saveSetting("", "", "kept", "yes") }
        assertTrue(notInClear(empty.resolve("hermes.db")))
    }

    /**
     * encryption R8: when one file cannot be encrypted, nothing is replaced and no key file is written: the
     * installation is as it was, in clear, and the failure names the file and says why.
     */
    @Test
    fun aFailureReplacesNothing() {
        val (protection, key) = ProtectionFile.choose(passphrase.toCharArray(), 1_000)
        for ((file, said) in listOf("learning.db" to "file is not a database", "backups/learning-2026-03-17.db.gz" to "Not in GZIP format")) {
            val dir = inClear()
            Files.writeString(dir.resolve(file), "This is not what it should be, and it is longer than the header of a database. ".repeat(4))
            val before = names(dir).associateWith { Files.readAllBytes(dir.resolve(it)).toList() }
            val failure = assertFailsWith<EncryptingException> { Encrypting(dir).encrypt(protection, key) }
            assertEquals(dir.resolve(file), failure.file)
            assertTrue(said in failure.why, failure.why)
            assertEquals(before, names(dir).associateWith { Files.readAllBytes(dir.resolve(it)).toList() })
            assertEquals(Protection.Undecided, ProtectionFile.read(dir))
        }
    }

    /**
     * encryption R8: a stop while the files are being encrypted leaves an installation in clear, and the next start
     * deletes what was being written; a stop once the key file is written, while the encrypted files take the place
     * of those in clear, is finished by the next start, with no key.
     */
    @Test
    fun aStopOnTheWayIsDealtWithAtTheNextStart() {
        val (protection, key) = ProtectionFile.choose(passphrase.toCharArray(), 1_000)
        val done = inClear().also { Encrypting(it).encrypt(protection, key) }

        // Stopped before the key file: encrypted files wait beside those in clear, under their temporary names.
        val early = inClear()
        val before = names(early).associateWith { Files.readAllBytes(early.resolve(it)).toList() }
        for (name in listOf("hermes.db", "learning.db", "backups/learning-2026-03-17.rows.gz.enc")) Files.copy(done.resolve(name), early.resolve("$name.encrypting"))
        Files.writeString(early.resolve("hermes.db.encrypting-journal"), "left by SQLite")
        Files.writeString(early.resolve("backups/learning-2026-03-18.db.tmp"), "a copy unzipped to be read")
        Encrypting(early).recover()
        assertEquals(before, names(early).associateWith { Files.readAllBytes(early.resolve(it)).toList() })
        assertEquals(Protection.Undecided, ProtectionFile.read(early))

        // Stopped after the key file, with one file already in its place.
        val late = inClear()
        for (name in encrypted - "protection.json" - "roles.json" - "hermes.db") Files.copy(done.resolve(name), late.resolve("$name.encrypting"))
        Files.copy(done.resolve("hermes.db"), late.resolve("hermes.db"), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        Files.copy(done.resolve("protection.json"), late.resolve("protection.pending.json"))
        Files.writeString(late.resolve("learning.db-journal"), "a journal in clear that must not be replayed")
        Encrypting(late).recover()
        assertEquals(encrypted, names(late))
        assertEquals(emptyList(), shows(late))
        assertHoldsEverything(late, assertNotNull(ProtectionFile.unlock(assertIs<Protection.Encrypted>(ProtectionFile.read(late)), passphrase.toCharArray())))
        // Nothing to do is nothing done.
        Encrypting(late).recover()
        assertEquals(encrypted, names(late))
    }

    /**
     * encryption R8: an encryption that stops once its key file is written is finished, never done again: another
     * passphrase chosen then would delete what waits to take its place, and leave the first key over files in clear.
     */
    @Test
    fun anEncryptionThatStoppedIsFinishedNotDoneAgain() {
        val (protection, key) = ProtectionFile.choose(passphrase.toCharArray(), 1_000)
        val dir = inClear()
        // What stops the replacement: the name that an encrypted file takes is the one of a directory.
        val obstacle = Files.createDirectories(dir.resolve("learning-damaged-2026-03-01.db.enc"))
        Files.writeString(obstacle.resolve("kept"), "not of HERMES")
        assertFailsWith<UnfinishedEncryptionException> { Encrypting(dir).encrypt(protection, key) }
        val waiting = names(dir).associateWith { Files.readAllBytes(dir.resolve(it)).toList() }
        assertTrue(waiting.keys.containsAll(listOf("protection.pending.json", "learning.db.encrypting", "learning-damaged-2026-03-01.db.enc.encrypting")), "${waiting.keys}")
        assertEquals(Protection.Undecided, ProtectionFile.read(dir))

        val (other, otherKey) = ProtectionFile.choose("another passphrase".toCharArray(), 1_000)
        assertFailsWith<UnfinishedEncryptionException> { Encrypting(dir).encrypt(other, otherKey) }
        assertEquals(waiting, names(dir).associateWith { Files.readAllBytes(dir.resolve(it)).toList() })

        Files.delete(obstacle.resolve("kept"))
        Files.delete(obstacle)
        Encrypting(dir).recover()
        assertEquals(encrypted, names(dir))
        assertEquals(emptyList(), shows(dir))
        assertHoldsEverything(dir, assertNotNull(ProtectionFile.unlock(assertIs<Protection.Encrypted>(ProtectionFile.read(dir)), passphrase.toCharArray())))
    }
}
