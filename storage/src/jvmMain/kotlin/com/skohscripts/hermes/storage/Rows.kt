package com.skohscripts.hermes.storage

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.sql.Connection

/** Why a stream of rows is not read: it is not one, or it does not end as it says. */
class RowsException(message: String) : IOException(message)

/** What a stream of rows held: the schema [version] of the store it was written from, and the rows of each table. */
data class RowsRead(val version: Long, val rows: Map<String, Long>)

/**
 * The content of a store as a stream (encryption § Design): its schema version, then each table with the names of
 * its columns and its rows, value by value. It is what an encrypted installation compresses and encrypts in place of
 * the file of the store, whose encrypted pages do not compress, and it is written with no file in clear on the way
 * (encryption R7, R12).
 */
internal object Rows {
    private val MAGIC = "HERMES rows\n".toByteArray()
    private const val FORMAT = 1
    private const val NULL = 0
    private const val INTEGER = 1
    private const val REAL = 2
    private const val TEXT = 3
    private const val BLOB = 4

    // A value larger than this one is no value of a store: a stream that claims one is refused before it is read.
    private const val VALUE_MAX = 1 shl 28
    private val NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")

    /** The tables of the store behind [connection], but SQLite's own, by name. */
    fun tables(connection: Connection): List<String> = connection.createStatement().use { statement ->
        statement.executeQuery("SELECT name FROM sqlite_schema WHERE type = 'table' AND name NOT LIKE 'sqlite_%' ORDER BY name").use { rows ->
            buildList { while (rows.next()) add(rows.getString(1)) }
        }
    }

    /** The columns of [table], in their order. */
    fun columns(connection: Connection, table: String): List<String> = connection.prepareStatement("SELECT name FROM pragma_table_info(?) ORDER BY cid").use { statement ->
        statement.setString(1, table)
        statement.executeQuery().use { rows -> buildList { while (rows.next()) add(rows.getString(1)) } }
    }

    private fun version(connection: Connection): Long = connection.createStatement().use { statement ->
        statement.executeQuery("PRAGMA user_version").use { if (it.next()) it.getLong(1) else 0L }
    }

    /**
     * Writes every table of the store behind [connection] to [out], which the caller closes; the rows written, by
     * table. The caller lets no write run meanwhile.
     */
    fun write(connection: Connection, out: OutputStream): Map<String, Long> {
        val data = DataOutputStream(out)
        data.write(MAGIC)
        data.writeInt(FORMAT)
        data.writeLong(version(connection))
        val written = linkedMapOf<String, Long>()
        for (table in tables(connection)) {
            val columns = columns(connection, table)
            data.writeByte(1)
            data.writeUTF(table)
            data.writeInt(columns.size)
            columns.forEach(data::writeUTF)
            var count = 0L
            connection.createStatement().use { statement ->
                statement.executeQuery("SELECT ${columns.joinToString { "\"$it\"" }} FROM \"$table\"").use { rows ->
                    while (rows.next()) {
                        data.writeByte(1)
                        for (column in 1..columns.size) {
                            when (val value = rows.getObject(column)) {
                                null -> data.writeByte(NULL)
                                is ByteArray -> {
                                    data.writeByte(BLOB)
                                    data.writeInt(value.size)
                                    data.write(value)
                                }
                                is Double, is Float -> {
                                    data.writeByte(REAL)
                                    data.writeDouble((value as Number).toDouble())
                                }
                                is Number -> {
                                    data.writeByte(INTEGER)
                                    data.writeLong(value.toLong())
                                }
                                else -> {
                                    val text = value.toString().toByteArray()
                                    data.writeByte(TEXT)
                                    data.writeInt(text.size)
                                    data.write(text)
                                }
                            }
                        }
                        count++
                    }
                }
            }
            data.writeByte(0)
            data.writeLong(count)
            written[table] = count
        }
        data.writeByte(0)
        data.flush()
        return written
    }

    /**
     * Reads the stream of rows [input] to its end. [begin] is told the schema version first; [table] is asked, for
     * each table and its columns, what takes its rows, each an array of `null`, `Long`, `Double`, `String` or
     * `ByteArray`, and answers `null` to count them only. Throws [RowsException] for a stream that is not one, that
     * names a table or a column that is no name, or whose counts are not those it holds.
     */
    fun read(input: InputStream, begin: (version: Long) -> Unit = {}, table: (name: String, columns: List<String>) -> ((Array<Any?>) -> Unit)? = { _, _ -> null }): RowsRead {
        val data = DataInputStream(input)
        fun damaged(): Nothing = throw RowsException("the rows do not read as they were written")
        try {
            if (!ByteArray(MAGIC.size).also(data::readFully).contentEquals(MAGIC)) throw RowsException("this is not the content of a store of HERMES")
            val format = data.readInt()
            if (format > FORMAT) throw RowsException("this content was written by a newer HERMES (format $format)")
            if (format < 1) damaged()
            val version = data.readLong()
            begin(version)
            val read = linkedMapOf<String, Long>()
            while (true) {
                val more = data.readByte().toInt()
                if (more == 0) break
                if (more != 1) damaged()
                val name = data.readUTF()
                val size = data.readInt()
                if (!NAME.matches(name) || name in read || size !in 1..1000) damaged()
                val columns = List(size) { data.readUTF() }
                if (columns.any { !NAME.matches(it) } || columns.toSet().size != size) damaged()
                val take = table(name, columns)
                var count = 0L
                while (true) {
                    val row = data.readByte().toInt()
                    if (row == 0) break
                    if (row != 1) damaged()
                    val values = arrayOfNulls<Any?>(size)
                    for (column in 0 until size) {
                        values[column] = when (data.readByte().toInt()) {
                            NULL -> null
                            INTEGER -> data.readLong()
                            REAL -> data.readDouble()
                            TEXT -> String(bytes(data))
                            BLOB -> bytes(data)
                            else -> damaged()
                        }
                    }
                    take?.invoke(values)
                    count++
                }
                if (data.readLong() != count) damaged()
                read[name] = count
            }
            if (data.read() >= 0) damaged()
            return RowsRead(version, read)
        } catch (e: EOFException) {
            throw RowsException("the rows are cut short")
        }
    }

    private fun bytes(data: DataInputStream): ByteArray {
        val size = data.readInt()
        if (size !in 0..VALUE_MAX) throw RowsException("the rows do not read as they were written")
        return ByteArray(size).also(data::readFully)
    }
}
