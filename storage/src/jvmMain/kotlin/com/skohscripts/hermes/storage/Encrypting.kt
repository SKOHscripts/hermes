package com.skohscripts.hermes.storage

import java.io.IOException
import java.io.InputStream
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.sql.Connection
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.io.path.name

/** The names of what HERMES keeps in a data directory (storage R14, machine-learning R41 to R43). */
object StoreFiles {
    /** The cache. */
    const val CACHE = "hermes.db"

    /** The learning base. */
    const val LEARNING = "learning.db"

    /** The directory of the automatic copies of the learning base, and of those of the two files kept before an upgrade (storage R36, machine-learning R41). */
    const val COPIES = "backups"

    /** The start of the name a damaged learning base is set aside under. */
    const val ASIDE = "learning-damaged-"

    /** The end of the name of a copy that an encrypted installation wrote: rows, compressed, then encrypted. */
    const val SEALED_COPY = ".rows.gz.enc"

    /** The end of the name of a file sealed as it is: a base set aside in clear, on an installation that became encrypted. */
    const val SEALED = ".enc"

    /** What SQLite may leave beside a file it writes. */
    val BESIDE = listOf("-journal", "-wal", "-shm")
}

/** What stopped the encryption of an installation (encryption R8): the [file] that failed, and why. Nothing was replaced. */
class EncryptingException(val file: Path, val why: String) : Exception("$file: $why")

/**
 * An encryption that stopped once its key was written (encryption R8), and [why]: the installation is encrypted
 * under the passphrase that was chosen, part of its files have their encrypted form and the others wait beside
 * theirs. The next start finishes it ([Encrypting.recover]); nothing is encrypted again before that.
 */
class UnfinishedEncryptionException(val why: String) : IOException("the encryption did not finish: $why")

/** Writing that is on the disk when it answers: a power cut after it finds what was written. */
internal object Durable {
    /** Asks the system to put the content of [file] on the disk. */
    fun sync(file: Path) = FileChannel.open(file, StandardOpenOption.WRITE).use { it.force(true) }

    /**
     * The same for the names of [directory]: a file renamed, created or deleted in it. A system that does not open
     * a directory for that keeps its names as it does.
     */
    fun syncNames(directory: Path) {
        try {
            FileChannel.open(directory, StandardOpenOption.READ).use { it.force(true) }
        } catch (e: IOException) {
            // Not offered here.
        }
    }
}

/**
 * Moving the files in clear of the data [directory] to encrypted ones (encryption R8). Each file is first written
 * encrypted beside the one in clear, and checked; only once all are, the key file is written under a name of its
 * own, the encrypted files take the names of those in clear, and the key file takes its name, last. A stop before
 * the key file is written leaves an installation in clear, and what was being written is deleted at the next start;
 * a stop after it is finished at the next start, which needs no key for that ([recover]).
 */
class Encrypting(private val directory: Path) {
    private val copies = directory.resolve(StoreFiles.COPIES)

    private fun files(of: Path): List<Path> = if (Files.isDirectory(of)) Files.list(of).use { all -> all.filter(Files::isRegularFile).toList() }.sortedBy { it.name } else emptyList()

    /**
     * What an earlier run left, dealt with before the state of the installation is read: an encryption that had
     * written its key file is finished, and one that had not leaves no trace.
     */
    fun recover() {
        if (Files.exists(directory.resolve(PENDING))) commit() else sweep()
    }

    private fun sweep() {
        for (file in files(directory) + files(copies)) {
            if (file.name.endsWith(TEMPORARY) || BESIDE_TEMPORARY.any { file.name.endsWith(it) } || UNZIPPED.matches(file.name) || UpgradeCopies.isUnfinished(file)) Files.delete(file)
        }
    }

    /**
     * Encrypts the installation with [key], whose key file is [protection] (encryption R8): the cache, the copies of
     * it and of the learning base kept before an upgrade, and the learning base, page by page; the automatic copies, as an encrypted installation writes them; a base set aside,
     * as it is. Throws [EncryptingException], with nothing replaced and no key file, when a file cannot be read,
     * encrypted, or read back as it was.
     */
    fun encrypt(protection: Protection.Encrypted, key: InstallationKey) {
        check(ProtectionFile.read(directory) == Protection.Undecided) { "the installation of $directory is already decided" }
        // An encryption whose key is written is finished, never done again: part of the files in clear are replaced
        // already, and what waits beside the others is what the first key encrypted.
        if (Files.exists(directory.resolve(PENDING))) throw UnfinishedEncryptionException("an earlier one waits to be finished")
        sweep()
        var current = directory
        try {
            for ((name, use) in listOf(StoreFiles.CACHE to KeyUse.CACHE, StoreFiles.LEARNING to KeyUse.LEARNING)) {
                current = directory.resolve(name)
                if (Files.isRegularFile(current) && Files.size(current) > 0) store(current, key.of(use))
            }
            for (file in files(copies)) {
                current = file
                CLEAR_COPY.matchEntire(file.name)?.let { copy(file, it.groupValues[1], key.of(KeyUse.COPIES)) }
                // With the key of the file whose place it takes (storage R37, machine-learning R41).
                UpgradeCopies.copyOf(file)?.let { store(file, key.of(if (it == StoreFiles.LEARNING) KeyUse.LEARNING else KeyUse.CACHE)) }
            }
            for (file in files(directory)) {
                current = file
                if (file.name.startsWith(StoreFiles.ASIDE) && !file.name.endsWith(StoreFiles.SEALED)) asIs(file, key.of(KeyUse.COPIES))
            }
            // Every encrypted file is on the disk before the key that says they replace the files in clear.
            current = directory
            for (file in files(directory) + files(copies)) if (file.name.endsWith(TEMPORARY)) Durable.sync(file)
            Durable.syncNames(copies)
            Durable.syncNames(directory)
        } catch (e: Exception) {
            sweep()
            throw EncryptingException(current, e.message ?: e::class.java.simpleName)
        }
        ProtectionFile.write(directory, protection, PENDING)
        try {
            commit()
        } catch (e: IOException) {
            throw UnfinishedEncryptionException(e.message ?: e::class.java.simpleName)
        }
    }

    /** The rows of each table of the store behind [connection], and its schema version: what an encrypted file must hold too. */
    private fun held(connection: Connection): Map<String, Long> = buildMap {
        connection.createStatement().use { statement ->
            statement.executeQuery("PRAGMA quick_check(1)").use { check(it.next() && it.getString(1) == "ok") { "the file fails the check of SQLite" } }
            statement.executeQuery("PRAGMA user_version").use { put("", if (it.next()) it.getLong(1) else 0L) }
            for (table in Rows.tables(connection)) statement.executeQuery("SELECT count(*) FROM \"$table\"").use { put(table, if (it.next()) it.getLong(1) else 0L) }
        }
    }

    private fun store(file: Path, key: ByteArray) {
        val encrypted = file.resolveSibling(file.name + TEMPORARY)
        val before = connection(file, null).use { clear ->
            val held = held(clear)
            // A copy without the pages that hold what was deleted, taken once SQLite has dealt with a journal left there.
            clear.prepareStatement("VACUUM INTO ?").use { statement ->
                statement.setString(1, encrypted.toString())
                statement.execute()
            }
            held
        }
        encryptInPlace(encrypted, key)
        check(notInClear(encrypted)) { "the encrypted file reads as one in clear" }
        val after = connection(encrypted, key).use(::held)
        check(before == after) { "the encrypted file does not hold what the file in clear holds" }
    }

    /** Encrypts the copy [file], named by its day, and by its number when the day has several (machine-learning R44). */
    private fun copy(file: Path, named: String, key: ByteArray) {
        val unzipped = file.resolveSibling("learning-$named.db.tmp")
        val encrypted = file.resolveSibling("learning-$named${StoreFiles.SEALED_COPY}$TEMPORARY")
        try {
            GZIPInputStream(Files.newInputStream(file)).use { Files.copy(it, unzipped, StandardCopyOption.REPLACE_EXISTING) }
            val written = LearningStore.open(unzipped).use { base -> GZIPOutputStream(Sealed.output(Files.newOutputStream(encrypted), key)).use(base::writeRows) }
            val read = Files.newInputStream(encrypted).use { sealed -> Rows.read(GZIPInputStream(Sealed.input(sealed, Sealed.head(sealed), key))).rows }
            check(read == written) { "the encrypted copy does not read back as it was written" }
        } finally {
            for (suffix in listOf("") + StoreFiles.BESIDE) Files.deleteIfExists(unzipped.resolveSibling(unzipped.name + suffix))
        }
    }

    private fun asIs(file: Path, key: ByteArray) {
        val encrypted = file.resolveSibling(file.name + StoreFiles.SEALED + TEMPORARY)
        Sealed.output(Files.newOutputStream(encrypted), key).use { Files.copy(file, it) }
        val read = Files.newInputStream(encrypted).use { sealed -> sha256(Sealed.input(sealed, Sealed.head(sealed), key)) }
        check(read.contentEquals(Files.newInputStream(file).use(::sha256))) { "the encrypted file does not read back as it was written" }
    }

    private fun sha256(input: InputStream): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(1 shl 16)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
        return digest.digest()
    }

    /**
     * Gives each encrypted file the name of the one in clear, deletes what stays in clear, and names the key file,
     * last. Every step can be done again: a stop on the way is finished by the next start.
     */
    private fun commit() {
        // A journal in clear left beside a store would be replayed into the encrypted one.
        for (name in listOf(StoreFiles.CACHE, StoreFiles.LEARNING)) for (suffix in StoreFiles.BESIDE) Files.deleteIfExists(directory.resolve(name + suffix))
        for (file in files(directory) + files(copies)) {
            if (file.name.endsWith(TEMPORARY)) Files.move(file, file.resolveSibling(file.name.removeSuffix(TEMPORARY)), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        }
        for (file in files(copies)) {
            val named = CLEAR_COPY.matchEntire(file.name)?.groupValues?.get(1)
            if (named != null && Files.exists(file.resolveSibling("learning-$named${StoreFiles.SEALED_COPY}"))) Files.delete(file)
        }
        for (file in files(directory)) {
            if (file.name.startsWith(StoreFiles.ASIDE) && !file.name.endsWith(StoreFiles.SEALED) && Files.exists(file.resolveSibling(file.name + StoreFiles.SEALED))) Files.delete(file)
        }
        // The names of the encrypted files are on the disk before the key file takes its own, which ends the encryption.
        Durable.syncNames(copies)
        Durable.syncNames(directory)
        Files.move(directory.resolve(PENDING), directory.resolve(ProtectionFile.NAME), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        Durable.syncNames(directory)
    }

    private companion object {
        /** The end of the name of a file that is being encrypted. */
        const val TEMPORARY = ".encrypting"

        /** The key file of an encryption that is replacing the files in clear. */
        const val PENDING = "protection.pending.json"
        val BESIDE_TEMPORARY = StoreFiles.BESIDE.map { TEMPORARY + it } + listOf("$PENDING.partial", "${ProtectionFile.NAME}.partial")
        val CLEAR_COPY = Regex("""learning-(\d{4}-\d{2}-\d{2}(?:-\d{1,3})?)\.db\.gz""")

        /** A copy in clear, unzipped to be read, and what SQLite may leave beside it. */
        val UNZIPPED = Regex("""learning-\d{4}-\d{2}-\d{2}(-\d{1,3})?\.db\.tmp(-journal|-wal|-shm)?""")
    }
}
