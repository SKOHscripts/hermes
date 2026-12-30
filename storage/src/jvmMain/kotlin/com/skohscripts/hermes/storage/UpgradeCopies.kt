package com.skohscripts.hermes.storage

import java.io.BufferedOutputStream
import java.io.OutputStream
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.sql.Connection
import java.time.LocalDate
import kotlin.io.path.name

/** A file of an older version that was left as it is: no checked copy of it could be kept first, or its upgrade failed (storage R36, machine-learning R41). */
class NotUpgradedException(message: String) : StoreOpenException(message)

/**
 * The copies of the cache and of the learning base kept before an upgrade (storage R36, R37, machine-learning R41), beside the automatic
 * copies of the base: `hermes-v<version>-<day>.db` and `learning-v<version>-<day>.db`. Each is a whole file, encrypted as the file was: the
 * HERMES of that version opens it once it has the name of the file.
 */
internal object UpgradeCopies {
    /** The copy that goes back from this version, and two more: a fault may be seen late, and who goes back and upgrades again makes another. */
    private const val KEPT = 3

    private const val PARTIAL = ".partial"
    private val COPY = Regex("""(hermes|learning)-v(\d+)-(\d{4}-\d{2}-\d{2})(?:-(\d+))?\.db""")
    private val UNFINISHED = Regex(COPY.pattern + """\.partial(-journal|-wal|-shm)?""")

    /** A copy [file] of a file of [version]. */
    class Copy(val file: Path, val version: Long)

    /** The name of the file that the copy [file] is of; `null` for what is no copy. */
    fun copyOf(file: Path): String? = COPY.matchEntire(file.name)?.let { "${it.groupValues[1]}.db" }

    /** Whether [file] is what a copy that did not end left. */
    fun isUnfinished(file: Path): Boolean = UNFINISHED.matches(file.name)

    /** The copies kept of [file], the oldest first. */
    fun list(file: Path): List<Copy> = list(file.resolveSibling(StoreFiles.COPIES), file.name)

    /** The copies of the file of that [name] that the [directory] of the copies holds, the oldest first. */
    fun list(directory: Path, name: String): List<Copy> {
        if (!Files.isDirectory(directory)) return emptyList()
        return Files.list(directory).use { it.toList() }.filter { copyOf(it) == name }.map { one -> COPY.matchEntire(one.name)!!.groupValues.let { it to Copy(one, it[2].toLong()) } }
            .sortedWith(compareBy({ (named) -> named[3] }, { (named) -> named[4].toIntOrNull() ?: 1 }, { (_, copy) -> copy.version }))
            .map { it.second }
    }

    /** The copy that a HERMES which knows the version [known] can go back to when a newer one upgraded [file] (storage R37); `null` when none did, or no copy is left. */
    fun before(file: Path, known: Long, key: ByteArray?): Path? {
        if (!Files.isRegularFile(file)) return null
        val newer = runCatching { connection(file, key).use(::version) > known }.getOrDefault(false)
        return if (newer) list(file).lastOrNull { it.version <= known }?.file else null
    }

    private fun version(connection: Connection): Long = connection.createStatement().use { statement -> statement.executeQuery("PRAGMA user_version").use { it.next(); it.getLong(1) } }

    /**
     * Keeps a checked copy of [file], which has [version], before anything changes in it, and gives the copy:
     * the one there is when it holds the same. Throws [NotUpgradedException] when none can be kept.
     */
    fun keep(file: Path, version: Long, key: ByteArray?, day: LocalDate): Path {
        val directory = file.resolveSibling(StoreFiles.COPIES)
        val name = "${file.name.removeSuffix(".db")}-v$version-$day"
        val partial = directory.resolve("$name.db$PARTIAL")
        try {
            Files.createDirectories(directory)
            SavedBase.deleteStore(partial)
            // SQLite reads the file, so that a journal left beside it counts: a copy of the bytes would miss it.
            val held = connection(file, key).use { source ->
                val held = content(source)
                list(file).lastOrNull { it.version == version && runCatching { connection(it.file, key).use(::content) }.getOrNull() == held }?.let { return it.file }
                source.prepareStatement("VACUUM INTO ?").use { statement ->
                    statement.setString(1, partial.toString())
                    statement.execute()
                }
                held
            }
            check(connection(partial, key).use(::content) == held) { "the copy does not hold what the file holds" }
            Durable.sync(partial)
            val copy = generateSequence(1) { it + 1 }.map { directory.resolve("$name${if (it == 1) "" else "-$it"}.db") }.first { !Files.exists(it) }
            Files.move(partial, copy, StandardCopyOption.ATOMIC_MOVE)
            Durable.syncNames(directory)
            Durable.syncNames(directory.toAbsolutePath().parent)
            return copy
        } catch (e: Exception) {
            runCatching { SavedBase.deleteStore(partial) }
            // The message of a file system error is the path alone.
            val why = if (e is FileSystemException || e.message == null) "${e::class.java.simpleName} ${e.message.orEmpty()}".trim() else e.message
            throw NotUpgradedException(
                "The ${if (file.name == StoreFiles.LEARNING) "learning base" else "local database"} $file was not upgraded, as no checked copy of it could be kept in $directory first: $why. Nothing was changed in it, and " +
                    "the HERMES before this one still opens it. Free some space on the disk or make that folder writable, then start HERMES again.",
            )
        }
    }

    /** Deletes the oldest copies of [file], beyond [KEPT]; the one [made] for the upgrade just done stays, whatever the clock says. */
    fun prune(file: Path, made: Path) {
        for (old in list(file).filter { it.file != made }.dropLast(KEPT - 1)) runCatching { Files.delete(old.file) }
    }

    /** What the store behind [connection] holds: its version and every row of its tables, once SQLite finds no fault in it. */
    private fun content(connection: Connection): List<Byte> {
        connection.createStatement().use { statement ->
            statement.executeQuery("PRAGMA quick_check(1)").use { check(it.next() && it.getString(1) == "ok") { "the file fails the check of SQLite" } }
        }
        val digest = MessageDigest.getInstance("SHA-256")
        BufferedOutputStream(DigestOutputStream(OutputStream.nullOutputStream(), digest)).use { Rows.write(connection, it) }
        return digest.digest().toList()
    }
}
