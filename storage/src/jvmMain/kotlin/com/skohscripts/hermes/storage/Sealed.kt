package com.skohscripts.hermes.storage

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Why a sealed file is not read (encryption R7, R13): it is not one, a newer HERMES wrote it, the key is not its key, or it was changed. */
class SealedException(message: String, /** Whether a newer HERMES wrote the file. */ val newer: Boolean = false) : IOException(message)

/**
 * What the head of a sealed file says of its key: [salt] and [cost] of the derivation when a passphrase of its own
 * sealed it (encryption R13), both `null` when a key of the installation did (R12).
 */
class SealedHead internal constructor(val salt: ByteArray?, val cost: Int?, internal val nonce: ByteArray, internal val bytes: ByteArray)

/**
 * A stream encrypted in authenticated blocks (encryption § Design): the copies of an encrypted installation, the
 * file on request, and a base set aside. Each file has a key of its own, drawn from the key it is given and a random
 * number of its head; each block of 64 KiB is encrypted with AES-256-GCM under its rank, with the head as associated
 * data, and the last one says that it is the last: a block changed, moved, missing or cut is refused, and so is a
 * file that was cut at a block.
 */
object Sealed {
    private const val BLOCK = 1 shl 16
    private const val TAG = 16
    private const val VERSION = 1
    private val MAGIC = "HERMES".toByteArray()
    private val random = SecureRandom()

    /** A passphrase's cost beyond this one is no cost HERMES wrote. */
    private const val COST_MAX = 100_000_000

    /**
     * What is written to the stream answered goes to [out], sealed with [key], a key of the installation. Closing it
     * writes the last block and closes [out].
     */
    fun output(out: OutputStream, key: ByteArray): OutputStream = writer(out, key, null, null)

    /** The same under [passphrase], whose salt and [cost] go in the head (encryption R13). */
    fun output(out: OutputStream, passphrase: CharArray, cost: Int = ProtectionFile.COST): OutputStream {
        val salt = ByteArray(16).also(random::nextBytes)
        return writer(out, passphraseKey(passphrase, salt, cost), salt, cost)
    }

    private fun writer(out: OutputStream, key: ByteArray, salt: ByteArray?, cost: Int?): OutputStream {
        val nonce = ByteArray(16).also(random::nextBytes)
        val head = java.io.ByteArrayOutputStream().also { bytes ->
            DataOutputStream(bytes).run {
                write(MAGIC)
                writeByte(0)
                writeByte(VERSION)
                writeByte(if (salt == null) 0 else 1)
                if (salt != null) {
                    write(salt)
                    writeInt(cost!!)
                }
                write(nonce)
            }
        }.toByteArray()
        out.write(head)
        return Writer(DataOutputStream(out), fileKey(key, nonce), head)
    }

    /**
     * Reads the head of the sealed stream [input]; throws [SealedException] for a stream that is not one or that a
     * newer HERMES wrote.
     */
    fun head(input: InputStream): SealedHead {
        val data = DataInputStream(input)
        val read = java.io.ByteArrayOutputStream()
        fun take(count: Int): ByteArray = ByteArray(count).also {
            try {
                data.readFully(it)
            } catch (e: EOFException) {
                throw SealedException("this is not a file that HERMES encrypted")
            }
            read.write(it)
        }
        if (!take(MAGIC.size + 1).contentEquals(MAGIC + 0)) throw SealedException("this is not a file that HERMES encrypted")
        val version = take(1)[0].toInt()
        if (version > VERSION) throw SealedException("this file was encrypted by a newer HERMES (format $version)", newer = true)
        val kind = take(1)[0].toInt()
        if (version < 1 || kind !in 0..1) throw SealedException("this is not a file that HERMES encrypted")
        val salt = if (kind == 1) take(16) else null
        val cost = if (kind == 1) ByteBuffer.wrap(take(4)).int.also { if (it !in 1..COST_MAX) throw SealedException("this is not a file that HERMES encrypted") } else null
        return SealedHead(salt, cost, take(16), read.toByteArray())
    }

    /**
     * What [input] holds after its [head], opened with [key], the key that sealed it; reading it throws
     * [SealedException] at the first block that the key does not open, and at a stream cut short.
     */
    fun input(input: InputStream, head: SealedHead, key: ByteArray): InputStream = Reader(DataInputStream(BufferedInputStream(input)), fileKey(key, head.nonce), head.bytes)

    /** What a stream sealed by a passphrase holds, opened with [passphrase] (encryption R13). */
    fun input(input: InputStream, head: SealedHead, passphrase: CharArray): InputStream =
        input(input, head, passphraseKey(passphrase, head.salt ?: throw SealedException("this file was not encrypted with a passphrase of its own"), head.cost!!))

    private fun fileKey(key: ByteArray, nonce: ByteArray): SecretKeySpec =
        SecretKeySpec(Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal("HERMES file".toByteArray() + nonce), "AES")

    // The rank of a block and whether it is the last: a number used once under the key of the file.
    private fun parameters(rank: Long, last: Boolean) = GCMParameterSpec(8 * TAG, ByteBuffer.allocate(12).putLong(rank).put(11, if (last) 1 else 0).array())

    private class Writer(private val out: DataOutputStream, private val key: SecretKeySpec, private val head: ByteArray) : OutputStream() {
        private val block = ByteArray(BLOCK)
        private var filled = 0
        private var rank = 0L
        private var closed = false

        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

        override fun write(bytes: ByteArray, offset: Int, length: Int) {
            var from = offset
            var left = length
            while (left > 0) {
                // A full block is written only once more comes: the last block is the one that says so.
                if (filled == BLOCK) seal(last = false)
                val taken = minOf(left, BLOCK - filled)
                System.arraycopy(bytes, from, block, filled, taken)
                filled += taken
                from += taken
                left -= taken
            }
        }

        private fun seal(last: Boolean) {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.ENCRYPT_MODE, key, parameters(rank++, last))
                updateAAD(head)
            }
            val sealed = cipher.doFinal(block, 0, filled)
            out.writeInt(sealed.size)
            out.write(sealed)
            filled = 0
        }

        override fun flush() = out.flush()

        override fun close() {
            if (closed) return
            closed = true
            out.use { seal(last = true) }
        }
    }

    private class Reader(private val input: DataInputStream, private val key: SecretKeySpec, private val head: ByteArray) : InputStream() {
        private var block = ByteArray(0)
        private var at = 0
        private var rank = 0L
        private var ended = false

        /** Reads the next block; `false` once the last one is read. */
        private fun next(): Boolean {
            if (ended) return false
            val sealed = try {
                val size = input.readInt()
                if (size !in TAG..BLOCK + TAG) throw SealedException("this file is damaged, or was changed outside HERMES")
                ByteArray(size).also(input::readFully)
            } catch (e: EOFException) {
                throw SealedException("this file is cut short")
            }
            // A block is the last one when nothing follows it: the key then says whether the file ends there.
            input.mark(1)
            val last = input.read() < 0
            input.reset()
            block = try {
                Cipher.getInstance("AES/GCM/NoPadding").apply {
                    init(Cipher.DECRYPT_MODE, key, parameters(rank++, last))
                    updateAAD(head)
                }.doFinal(sealed)
            } catch (e: GeneralSecurityException) {
                throw SealedException(if (rank == 1L) "this is not the key of this file, or the file was changed outside HERMES" else "this file is damaged, or was changed outside HERMES")
            }
            at = 0
            ended = last
            return true
        }

        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xff
        }

        override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            while (at == block.size) if (!next()) return -1
            val taken = minOf(length, block.size - at)
            System.arraycopy(block, at, bytes, offset, taken)
            at += taken
            return taken
        }

        override fun close() = input.close()
    }
}
