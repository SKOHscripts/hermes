package com.skohscripts.hermes.storage

import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.io.path.name

/**
 * What a learning base holds of what cannot be computed again: its work items, its events, its recorded forecasts,
 * the day its record began and the day of its last refresh (machine-learning R42, R44).
 */
data class BaseContent(val items: Long, val events: Long, val forecasts: Long, val firstDay: String?, val lastDay: String?) {
    /** The counts a copy must share with its base, in words. */
    fun counts() = "$items work items, $events events and $forecasts forecasts"
}

/**
 * The base as it was between two writes, in a [file] of its own: what it held, and the [revision] it was taken at,
 * which the base is told once the copy is kept ([LearningStore.copied]).
 */
data class BaseSnapshot(val file: Path, val content: BaseContent, val revision: Long)

/** An automatic copy of the learning base: its day, `YYYY-MM-DD`, its file and its size in bytes. */
data class BaseCopy(val day: String, val file: Path, val bytes: Long)

/**
 * The keys of the copies of an encrypted installation (encryption R12): the one of the [base], which its snapshot
 * keeps, and the one that seals the [copies].
 */
class CopyKeys(val base: ByteArray, val copies: ByteArray)

/**
 * The automatic copies of the learning base, in a [directory] of their own (machine-learning R42). An installation
 * in clear keeps the file of the base, compressed: `learning-<day>.db.gz`. An encrypted one, which has [keys], keeps
 * the rows of the base, compressed then encrypted: `learning-<day>.rows.gz.enc` (encryption R12). Its functions are
 * blocking.
 */
class LearningCopies(private val directory: Path, private val keys: CopyKeys? = null) {

    /** The copies kept, by day; none while the directory does not exist. */
    fun list(): List<BaseCopy> {
        if (!Files.isDirectory(directory)) return emptyList()
        return Files.list(directory).use { files -> files.toList() }
            .mapNotNull { file -> COPY.matchEntire(file.name)?.let { BaseCopy(it.groupValues[1], file, Files.size(file)) } }
            .sortedBy { it.day }
    }

    /** Whether [copy] is one that an encrypted installation wrote. */
    fun sealed(copy: BaseCopy): Boolean = copy.file.name.endsWith(StoreFiles.SEALED_COPY)

    /**
     * The rows of the sealed [copy], as the base wrote them ([LearningStore.writeRows]), opened with the key of the
     * copies; the caller closes the stream. Throws [SealedException] for a copy that the key does not open.
     */
    fun rows(copy: BaseCopy): InputStream {
        val file = Files.newInputStream(copy.file)
        try {
            return GZIPInputStream(Sealed.input(file, Sealed.head(file), checkNotNull(keys) { "an installation in clear reads no encrypted copy" }.copies))
        } catch (e: Throwable) {
            file.close()
            throw e
        }
    }

    /** The file the base writes its snapshot of [day] into, in the directory of the copies, created when missing. */
    fun snapshotFile(day: String): Path {
        Files.createDirectories(directory)
        return directory.resolve("learning-$day.db.tmp").also(Files::deleteIfExists)
    }

    /**
     * Keeps [snapshot] as the copy of [day] (machine-learning R42): checks that it opens as a learning base and
     * holds what the base held, compresses it, reads the compressed file back, and only then gives it its name. A
     * copy that fails any of these leaves no file, and the copies of the other days stay; the snapshot is deleted
     * either way.
     */
    fun write(day: String, snapshot: BaseSnapshot): BaseCopy {
        if (keys != null) return writeSealed(day, snapshot, keys)
        val partial = directory.resolve("learning-$day.db.gz.partial")
        try {
            val held = LearningStore.open(snapshot.file).use { it.content() }
            check(held == snapshot.content) { "the copy holds ${held.counts()}, and the base ${snapshot.content.counts()}" }
            val written = sha256(Files.newInputStream(snapshot.file), GZIPOutputStream(Files.newOutputStream(partial)))
            val read = sha256(GZIPInputStream(Files.newInputStream(partial)), null)
            check(written.contentEquals(read)) { "the compressed copy does not read back as it was written" }
            val file = directory.resolve("learning-$day.db.gz")
            Files.move(partial, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            return BaseCopy(day, file, Files.size(file))
        } finally {
            Files.deleteIfExists(partial)
            Files.deleteIfExists(snapshot.file)
        }
    }

    /**
     * The copy of an encrypted installation (encryption R12): the snapshot, which the key of the base encrypts, is
     * opened and compared with the base as a copy in clear is; its rows are compressed, then sealed with the key of
     * the copies, with no file in clear on the way; the sealed file is read back and its rows counted, and only then
     * it gets its name.
     */
    private fun writeSealed(day: String, snapshot: BaseSnapshot, keys: CopyKeys): BaseCopy {
        val partial = directory.resolve("learning-$day${StoreFiles.SEALED_COPY}.partial")
        try {
            val written = LearningStore.open(snapshot.file, keys.base).use { base ->
                val held = base.content()
                check(held == snapshot.content) { "the copy holds ${held.counts()}, and the base ${snapshot.content.counts()}" }
                GZIPOutputStream(Sealed.output(Files.newOutputStream(partial), keys.copies)).use(base::writeRows)
            }
            val read = rows(BaseCopy(day, partial, 0)).use { Rows.read(it).rows }
            check(read == written) { "the encrypted copy does not read back as it was written" }
            val file = directory.resolve("learning-$day${StoreFiles.SEALED_COPY}")
            Files.move(partial, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            return BaseCopy(day, file, Files.size(file))
        } finally {
            Files.deleteIfExists(partial)
            for (suffix in listOf("", "-journal", "-wal", "-shm")) Files.deleteIfExists(snapshot.file.resolveSibling(snapshot.file.name + suffix))
        }
    }

    /** Deletes the copies of the days that are not in [keep], and nothing else; the days deleted. */
    fun prune(keep: Set<String>): List<String> = list().filter { it.day !in keep }.map { Files.delete(it.file); it.day }.distinct()

    /**
     * Deletes every copy, and what a copy that did not end left beside them: its snapshot, with the journal SQLite
     * may have left, and its compressed file (machine-learning R8). No other file of the directory is touched; the
     * days of the copies deleted.
     */
    fun clear(): List<String> {
        if (Files.isDirectory(directory)) Files.list(directory).use { files -> files.toList() }.filter { UNFINISHED.matches(it.name) }.forEach(Files::delete)
        return prune(emptySet())
    }

    private companion object {
        val COPY = Regex("""learning-(\d{4}-\d{2}-\d{2})\.(db\.gz|rows\.gz\.enc)""")

        /**
         * What a copy that did not end leaves: `learning-<day>.db.tmp`, its journal, and `learning-<day>.db.gz.partial`
         * or `learning-<day>.rows.gz.enc.partial`.
         */
        val UNFINISHED = Regex("""learning-\d{4}-\d{2}-\d{2}\.(db\.(tmp(-journal|-wal|-shm)?|gz\.partial)|rows\.gz\.enc\.partial)""")

        /** The SHA-256 of what [input] gives, written to [output] on the way when there is one; both are closed. */
        fun sha256(input: InputStream, output: OutputStream?): ByteArray {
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
}
