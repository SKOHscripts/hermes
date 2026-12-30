package com.skohscripts.hermes.storage

import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.zip.GZIPInputStream
import kotlin.io.path.name

/**
 * What a learning base holds of what cannot be computed again: its work items, its events, its recorded forecasts and
 * predictions, the day its record began and the day of its last refresh (machine-learning R42, R44).
 */
data class BaseContent(val items: Long, val events: Long, val forecasts: Long, val firstDay: String?, val lastDay: String?, val comments: Long = 0, val predictions: Long = 0) {
    /** The counts a copy must share with its base, in words. */
    fun counts() = "$items work items, $events events, $comments comments, $forecasts forecasts and $predictions predictions"
}

/**
 * The base as it was between two writes, in a [file] of its own: what it held, and the [revision] it was taken at,
 * which the base is told once the copy is kept ([LearningStore.copied]).
 */
data class BaseSnapshot(val file: Path, val content: BaseContent, val revision: Long)

/**
 * An automatic copy of the learning base: its day, `YYYY-MM-DD`, its file and its size in bytes. A day has one copy,
 * and one more for each base that a restore replaced on that day (machine-learning R44), whose [number] starts at 2.
 */
data class BaseCopy(val day: String, val file: Path, val bytes: Long, val number: Int = 1) {
    /** What names the copy among the others: its day, followed by its number when it is not the first of the day. */
    val id: String get() = if (number == 1) day else "$day-$number"
}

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
            .mapNotNull { file ->
                COPY.matchEntire(file.name)?.let { BaseCopy(it.groupValues[1], file, Files.size(file), it.groupValues[2].ifEmpty { "1" }.toInt()) }
            }
            .sortedWith(compareBy({ it.day }, { it.number }))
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

    /**
     * Writes into [target] the base that [copy] holds, as the installation keeps its base, and opens it
     * (machine-learning R43, R44): [SavedBase.restore].
     */
    fun restore(copy: BaseCopy, target: Path): LearningStore = SavedBase.restore({ Files.newInputStream(copy.file) }, target, keys?.base, copies = keys?.copies)

    /**
     * The files of a base being saved on request (machine-learning R44), under a name of their own in the directory
     * of the copies, created when missing: the snapshot of the base, then the file to send.
     */
    fun savingFiles(): Pair<Path, Path> {
        Files.createDirectories(directory)
        val name = "learning-save-" + java.util.HexFormat.of().formatHex(ByteArray(8).also(java.security.SecureRandom()::nextBytes))
        return directory.resolve("$name.db.tmp") to directory.resolve("$name.partial")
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
     * either way. With [beside], a day that has a copy keeps it, and the snapshot is one more copy of the day
     * (machine-learning R44): what a restore replaced never takes the place of a copy.
     */
    fun write(day: String, snapshot: BaseSnapshot, beside: Boolean = false): BaseCopy {
        val number = if (beside) (list().filter { it.day == day }.maxOfOrNull { it.number } ?: 0) + 1 else 1
        val name = "learning-$day" + (if (number == 1) "" else "-$number") + if (keys != null) StoreFiles.SEALED_COPY else ".db.gz"
        val partial = directory.resolve("$name.partial")
        try {
            if (keys != null) {
                // The copy of an encrypted installation (encryption R12): the rows of the snapshot, compressed, then
                // sealed with the key of the copies, with no file in clear on the way.
                SavedBase.sealRows(snapshot, keys.base, partial, { Sealed.output(it, keys.copies) }, { Sealed.input(it, Sealed.head(it), keys.copies) })
            } else {
                SavedBase.compress(snapshot, partial)
            }
            val file = directory.resolve(name)
            // On the disk before it bears the name of a copy: a power cut leaves a whole copy, or none.
            Durable.sync(partial)
            Files.move(partial, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            Durable.syncNames(directory)
            return BaseCopy(day, file, Files.size(file), number)
        } finally {
            Files.deleteIfExists(partial)
            SavedBase.deleteStore(snapshot.file)
        }
    }

    /** Deletes the copies of the days that are not in [keep], and nothing else; the days deleted. */
    fun prune(keep: Set<String>): List<String> = list().filter { it.day !in keep }.map { Files.delete(it.file); it.day }.distinct()

    /** The copies of the base kept before an upgrade (machine-learning R41). */
    fun beforeUpgrades(): List<Path> = UpgradeCopies.list(directory, StoreFiles.LEARNING).map { it.file }

    /**
     * Deletes every copy, those kept before an upgrade included, and what a copy that did not end left beside them: its
     * snapshot, with the journal SQLite may have left, and its compressed file (machine-learning R8). No other file of the
     * directory is touched; the number of copies deleted.
     */
    fun clear(): Int {
        tidy()
        val all = list().map { it.file } + beforeUpgrades()
        all.forEach(Files::delete)
        return all.size
    }

    /**
     * Deletes what a copy that did not end, or a file on request that was not sent, left in the directory; called
     * while none is being written.
     */
    fun tidy() {
        if (Files.isDirectory(directory)) Files.list(directory).use { files -> files.toList() }.filter { UNFINISHED.matches(it.name) }.forEach(Files::delete)
    }

    private companion object {
        // The first copy of a day bears no number; the others start at 2.
        val COPY = Regex("""learning-(\d{4}-\d{2}-\d{2})(?:-([2-9]|[1-9]\d{1,2}))?\.(?:db\.gz|rows\.gz\.enc)""")

        /**
         * What a copy that did not end leaves: `learning-<day>.db.tmp`, its journal, and `learning-<day>.db.gz.partial`
         * or `learning-<day>.rows.gz.enc.partial`; and what a file on request that was not sent leaves,
         * `learning-save-<number>.db.tmp` and `learning-save-<number>.partial`.
         */
        val UNFINISHED = Regex("""learning-(\d{4}-\d{2}-\d{2}(-\d{1,3})?\.(db\.(tmp(-journal|-wal|-shm)?|gz\.partial)|rows\.gz\.enc\.partial)|save-[0-9a-f]+\.(db\.tmp(-journal|-wal|-shm)?|partial))""")
    }
}
