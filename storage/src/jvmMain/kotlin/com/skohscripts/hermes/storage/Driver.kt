package com.skohscripts.hermes.storage

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import org.sqlite.mc.SQLiteMCChacha20Config
import java.nio.file.Files
import java.nio.file.Path
import java.sql.Connection
import java.sql.DriverManager
import java.util.HexFormat
import java.util.Properties
import java.util.logging.Level
import java.util.logging.Logger

/**
 * The loggers of the SQLite driver, held at warnings (encryption R6): at its most verbose level the driver writes
 * the statement that gives a store its key, key included. Whatever level of logging is asked, it stays silent.
 */
internal object DriverLogs {
    // Kept here: the JDK forgets the level of a logger that nothing holds.
    private val jdk = Logger.getLogger("org.sqlite")

    fun quiet() {
        // Read by the SLF4J binding of the application when the driver makes its loggers, at its first connection.
        System.setProperty("org.slf4j.simpleLogger.log.org.sqlite", "warn")
        jdk.level = Level.WARNING
    }
}

/**
 * What the driver is told to open a store with [key], 32 bytes, or without one (encryption R7): ChaCha20-Poly1305
 * page by page, the key given as it is, with no derivation of the library's own.
 */
internal fun storeProperties(key: ByteArray?): Properties {
    DriverLogs.quiet()
    val told = if (key == null) Properties() else SQLiteMCChacha20Config.getDefault().withRawUnsaltedKey(key).build().toProperties()
    // A project of 100,000 work items takes more than the 3 s of the driver to write, and a page that reads meanwhile would fail.
    return told.apply { setProperty("busy_timeout", "$BUSY_MILLIS") }
}

/** How long a reading waits for a writing that holds the file (storage R38). */
internal const val BUSY_MILLIS = 30_000

/** The driver of the store [file], which [key] encrypts when there is one. */
internal fun storeDriver(file: Path, key: ByteArray?): JdbcSqliteDriver = JdbcSqliteDriver("jdbc:sqlite:$file", storeProperties(key))

/** A connection of its own to the SQLite [file], opened with [key] when there is one; the caller closes it. */
internal fun connection(file: Path, key: ByteArray?): Connection = DriverManager.getConnection("jdbc:sqlite:$file", storeProperties(key))

/**
 * Encrypts the SQLite file [file], in clear, in place with [key] (encryption R8): the library's own re-keying, which
 * takes the key as it is and writes every page again.
 */
internal fun encryptInPlace(file: Path, key: ByteArray) {
    connection(file, null).use { clear ->
        clear.createStatement().use { it.execute("PRAGMA rekey = \"x'${HexFormat.of().formatHex(key)}'\"") }
    }
}

private val SQLITE_HEADER = "SQLite format 3\u0000".toByteArray()

/**
 * Whether [file] holds something that does not begin as a SQLite file in clear does: an encrypted store, or no
 * store at all. An empty file is a store in clear that nothing was written to.
 */
fun notInClear(file: Path): Boolean {
    if (!Files.isRegularFile(file) || Files.size(file) == 0L) return false
    val head = Files.newInputStream(file).use { it.readNBytes(SQLITE_HEADER.size) }
    return !head.contentEquals(SQLITE_HEADER)
}
