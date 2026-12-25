package com.skohscripts.hermes.storage

import org.sqlite.SQLiteConnection
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.sql.DriverManager
import java.sql.SQLException
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipException

/** Why a saved base was not restored (machine-learning R44, encryption R13). */
class SavedBaseException(val problem: Problem) : IOException(problem.name) {
    enum class Problem {
        /** No learning base of HERMES, in any of the forms it saves one. */
        NOT_A_BASE,

        /** Encrypted under a passphrase that is not the one given, or damaged: the two cannot be told apart. */
        WRONG_PASSPHRASE,

        /** Encrypted with the key of an installation that is not this one, or damaged. */
        ANOTHER_INSTALLATION,

        /**
         * A base too large: one in clear that an encrypted installation would read in memory rather than write it in
         * clear, or a file that decompresses beyond what a base holds.
         */
        TOO_LARGE,
    }
}

/** How a saved base is written, read from its first bytes (machine-learning R44, encryption R13). */
enum class SavedForm {
    /** The file of a base, compressed: what an installation in clear saves and copies. */
    COMPRESSED,

    /** The rows of a base, compressed then encrypted under a passphrase of the file: what an encrypted installation saves. */
    PASSPHRASE,

    /** The same under the key of an installation: an automatic copy of an encrypted installation. */
    INSTALLATION,
}

/**
 * A learning base saved outside its file (machine-learning R42, R44, encryption R12, R13): an automatic copy, or the
 * file on request, written by an installation in clear or by an encrypted one, and restored into either. Its
 * functions are blocking.
 */
object SavedBase {
    /** A base in clear is read in memory by an encrypted installation, up to this size once decompressed. */
    internal const val MEMORY_LIMIT = 512 * 1024 * 1024

    /** A saved base is not decompressed beyond this size: a few megabytes of a compressed file can hold far more. */
    internal const val UNZIPPED_LIMIT = 8L shl 30

    /** What [input] gives, up to [limit] bytes: beyond, the file is refused as too large. */
    private class Bounded(private val input: InputStream, private val limit: Long) : InputStream() {
        private var read = 0L

        private fun count(n: Int): Int {
            if (n > 0) {
                read += n
                if (read > limit) throw SavedBaseException(SavedBaseException.Problem.TOO_LARGE)
            }
            return n
        }

        override fun read(): Int = input.read().also { if (it >= 0) count(1) }

        override fun read(b: ByteArray, off: Int, len: Int): Int = count(input.read(b, off, len))

        override fun close() = input.close()
    }

    /** What the compressed [input] holds, read up to [limit] bytes. */
    internal fun unzip(input: InputStream, limit: Long = UNZIPPED_LIMIT): InputStream = Bounded(GZIPInputStream(input), limit)

    private val GZIP = byteArrayOf(0x1f, 0x8b.toByte())

    /** The form of the saved base that [source] opens; [SavedBaseException] for what is none, [NewerStoreException] for a file of a newer HERMES. */
    fun form(source: () -> InputStream): SavedForm = BufferedInputStream(source()).use { input ->
        input.mark(GZIP.size)
        val first = input.readNBytes(GZIP.size)
        input.reset()
        if (first.contentEquals(GZIP)) return SavedForm.COMPRESSED
        if (sealedHead(input).salt != null) SavedForm.PASSPHRASE else SavedForm.INSTALLATION
    }

    private fun sealedHead(input: InputStream): SealedHead = try {
        Sealed.head(input)
    } catch (e: SealedException) {
        if (e.newer) throw NewerStoreException(NEWER) else throw SavedBaseException(SavedBaseException.Problem.NOT_A_BASE)
    }

    /**
     * Writes the base of [snapshot] into [into] as an installation in clear saves it (machine-learning R42): the
     * snapshot is checked against the base, compressed, and the compressed file read back.
     */
    internal fun compress(snapshot: BaseSnapshot, into: Path) {
        val held = LearningStore.open(snapshot.file).use { it.content() }
        check(held == snapshot.content) { "the copy holds ${held.counts()}, and the base ${snapshot.content.counts()}" }
        val written = sha256(Files.newInputStream(snapshot.file), GZIPOutputStream(Files.newOutputStream(into)))
        val read = sha256(GZIPInputStream(Files.newInputStream(into)), null)
        check(written.contentEquals(read)) { "the compressed copy does not read back as it was written" }
    }

    /**
     * Writes the base of [snapshot], which [baseKey] opens, into [into] as an encrypted installation saves it
     * (encryption R12): its rows, compressed, then encrypted by [seal], with no file in clear on the way; the file is
     * read back through [unseal] and its rows counted.
     */
    internal fun sealRows(snapshot: BaseSnapshot, baseKey: ByteArray, into: Path, seal: (OutputStream) -> OutputStream, unseal: (InputStream) -> InputStream) {
        val written = LearningStore.open(snapshot.file, baseKey).use { base ->
            val held = base.content()
            check(held == snapshot.content) { "the copy holds ${held.counts()}, and the base ${snapshot.content.counts()}" }
            GZIPOutputStream(seal(Files.newOutputStream(into))).use(base::writeRows)
        }
        val read = Files.newInputStream(into).use { file -> GZIPInputStream(unseal(file)).use { Rows.read(it).rows } }
        check(read == written) { "the encrypted copy does not read back as it was written" }
    }

    /**
     * The file on request (machine-learning R44): the base of [snapshot] written into [into], which must not exist.
     * An installation in clear, which has no [baseKey], writes a copy as its automatic ones; an encrypted one writes
     * the rows of the base, compressed then encrypted under [passphrase], which is the file's alone and is kept
     * nowhere (encryption R13). The snapshot is deleted either way, and a failure leaves no file.
     */
    fun save(snapshot: BaseSnapshot, into: Path, baseKey: ByteArray? = null, passphrase: CharArray? = null, cost: Int = ProtectionFile.COST) {
        try {
            if (baseKey == null) {
                compress(snapshot, into)
            } else {
                val typed = checkNotNull(passphrase) { "the file of an encrypted installation has a passphrase" }
                sealRows(snapshot, baseKey, into, { Sealed.output(it, typed, cost) }, { Sealed.input(it, Sealed.head(it), typed) })
            }
        } catch (e: Throwable) {
            Files.deleteIfExists(into)
            throw e
        } finally {
            deleteStore(snapshot.file)
        }
    }

    /**
     * Writes into [target], which must not exist, the base that [source] saved, as this installation keeps its base:
     * encrypted with [key], or in clear without one; the base, open (machine-learning R44). A file under a
     * passphrase opens with [passphrase], an automatic copy of an encrypted installation with its key of the
     * [copies]. A base in clear given to an encrypted installation is read in memory, so that nothing of it is
     * written in clear (encryption R7). Throws [SavedBaseException] for what is no base or does not open, and
     * [NewerStoreException] for a base that a newer HERMES saved; a failure leaves no file.
     */
    fun restore(source: () -> InputStream, target: Path, key: ByteArray? = null, passphrase: CharArray? = null, copies: ByteArray? = null): LearningStore {
        check(!Files.exists(target)) { "the file $target exists" }
        val form = form(source)
        try {
            val base = when (form) {
                SavedForm.COMPRESSED -> if (key == null) unzipped(source, target) else fromMemory(source, target, key)
                SavedForm.PASSPHRASE -> fromSealed(source, target, key, SavedBaseException.Problem.WRONG_PASSPHRASE) { input, head ->
                    Sealed.input(input, head, passphrase ?: throw SavedBaseException(SavedBaseException.Problem.WRONG_PASSPHRASE))
                }
                SavedForm.INSTALLATION -> fromSealed(source, target, key, SavedBaseException.Problem.ANOTHER_INSTALLATION) { input, head ->
                    Sealed.input(input, head, copies ?: throw SavedBaseException(SavedBaseException.Problem.ANOTHER_INSTALLATION))
                }
            }
            try {
                // A SQLite file at the version of a learning base, with other tables, opens: what it holds tells it.
                base.content()
            } catch (e: Throwable) {
                base.close()
                throw e
            }
            return base
        } catch (e: Throwable) {
            deleteStore(target)
            throw when (e) {
                is SavedBaseException, is NewerStoreException -> e
                // What does not decompress, is no SQLite file, or holds other tables than a learning base.
                is ZipException, is java.io.EOFException, is RowsException, is StoreOpenException, is SQLException -> SavedBaseException(SavedBaseException.Problem.NOT_A_BASE).apply { initCause(e) }
                else -> e
            }
        }
    }

    /** In clear on both sides: the file of the base as it was saved, opened as a base is. */
    private fun unzipped(source: () -> InputStream, target: Path): LearningStore {
        unzip(source()).use { Files.copy(it, target) }
        return LearningStore.open(target)
    }

    /** The rows of a sealed file, written as the installation keeps its base. */
    private fun fromSealed(source: () -> InputStream, target: Path, key: ByteArray?, problem: SavedBaseException.Problem, open: (InputStream, SealedHead) -> InputStream): LearningStore =
        source().use { input ->
            try {
                unzip(open(input, sealedHead(input))).use { rows -> LearningStore.fromRows(target, rows, key) }
            } catch (e: SealedException) {
                throw SavedBaseException(problem)
            }
        }

    /**
     * A base in clear, for an encrypted installation: SQLite opens it from the memory it was decompressed into, and
     * its rows are written to the encrypted base.
     */
    private fun fromMemory(source: () -> InputStream, target: Path, key: ByteArray): LearningStore {
        val rows = ByteArrayOutputStream()
        try {
            val bytes = unzip(source(), MEMORY_LIMIT.toLong()).use { it.readAllBytes() }
            DriverLogs.quiet()
            DriverManager.getConnection("jdbc:sqlite::memory:").use { connection ->
                connection.unwrap(SQLiteConnection::class.java).deserialize("main", bytes)
                // The compressed rows of 100,000 work items take a few megabytes.
                GZIPOutputStream(rows).use { Rows.write(connection, it) }
            }
        } catch (e: OutOfMemoryError) {
            // The memory of this run holds less than the limit: the base is refused, and the run goes on.
            throw SavedBaseException(SavedBaseException.Problem.TOO_LARGE)
        }
        return GZIPInputStream(ByteArrayInputStream(rows.toByteArray())).use { LearningStore.fromRows(target, it, key) }
    }

    /**
     * Gives the base written in [candidate] the name [file], which it replaces (machine-learning R44), once it is on
     * the disk: a power cut leaves the base replaced or the one restored, whole.
     */
    fun replace(candidate: Path, file: Path) {
        Durable.sync(candidate)
        Files.move(candidate, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        Durable.syncNames(file.toAbsolutePath().parent)
    }

    /** Deletes the store [file] and what SQLite left beside it. */
    fun deleteStore(file: Path) {
        for (suffix in listOf("", "-journal", "-wal", "-shm")) Files.deleteIfExists(file.resolveSibling(file.fileName.toString() + suffix))
    }

    internal const val NEWER = "This base was saved by a newer HERMES."

    /** The SHA-256 of what [input] gives, written to [output] on the way when there is one; both are closed. */
    private fun sha256(input: InputStream, output: OutputStream?): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        input.use { source ->
            (output ?: OutputStream.nullOutputStream()).use { sink ->
                val buffer = ByteArray(1 shl 16)
                while (true) {
                    val n = source.read(buffer)
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                    sink.write(buffer, 0, n)
                }
            }
        }
        return digest.digest()
    }
}
