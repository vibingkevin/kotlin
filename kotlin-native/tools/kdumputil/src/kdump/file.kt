package kdump

import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.PushbackInputStream
import java.util.zip.CRC32
import java.util.zip.Inflater

private val GZIP_MAGIC = byteArrayOf(0x1f.toByte(), 0x8b.toByte())

/**
 * Wraps the stream in a gzip decoder if it starts with gzip magic.
 * Parallel dump writes concatenated gzip members; all members are inflated.
 */
fun InputStream.maybeDecompress(): InputStream {
    val pushback = PushbackInputStream(this, GZIP_MAGIC.size)
    val header = ByteArray(GZIP_MAGIC.size)
    val count = pushback.read(header)
    if (count > 0) {
        pushback.unread(header, 0, count)
    }
    return if (count == GZIP_MAGIC.size && header.contentEquals(GZIP_MAGIC)) {
        ConcatenatedGzipInputStream(pushback)
    } else {
        pushback
    }
}

fun File.readDump() = inputStream().maybeDecompress().buffered().run { PushbackInputStream(this) }.readDump()

/**
 * Inflates concatenated gzip members.
 *
 * [java.util.zip.GZIPInputStream] reads ahead into an internal buffer and does not
 * push those bytes back, so the next member header is lost. This reader uses a
 * raw [Inflater] and unread()s [Inflater.getRemaining] before the trailer, which
 * is where a following member's header sits.
 */
private class ConcatenatedGzipInputStream(source: InputStream) : InputStream() {
    private val input = PushbackInputStream(source, INPUT_CHUNK)
    private val inflater = Inflater(true)
    private val crc = CRC32()
    private val inBuf = ByteArray(INPUT_CHUNK)
    private var inLen = 0
    private var produced = 0L
    private var memberOpen = false
    private var finished = false

    override fun read(): Int {
        val buffer = ByteArray(1)
        val n = read(buffer, 0, 1)
        return if (n <= 0) -1 else buffer[0].toInt() and 0xFF
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        while (true) {
            if (finished) return -1
            if (!memberOpen && !openMember()) {
                finished = true
                return -1
            }
            val n = inflater.inflate(b, off, len)
            if (n > 0) {
                crc.update(b, off, n)
                produced += n.toLong()
                return n
            }
            if (inflater.finished()) {
                finishMember()
                continue
            }
            if (inflater.needsInput()) {
                fillInflater()
                continue
            }
            throw IOException("gzip inflater made no progress")
        }
    }

    private var closed = false

    override fun close() {
        if (closed) return
        closed = true
        inflater.end()
        input.close()
    }

    private fun openMember(): Boolean {
        val header = ByteArray(GZIP_HEADER_SIZE)
        var got = 0
        while (got < header.size) {
            val n = input.read(header, got, header.size - got)
            if (n < 0) {
                if (got == 0) return false
                throw EOFException("truncated gzip header")
            }
            got += n
        }
        if (header[0] != GZIP_MAGIC[0] || header[1] != GZIP_MAGIC[1]) {
            throw IOException("bad gzip magic")
        }
        if (header[2].toInt() != DEFLATE_METHOD) {
            throw IOException("unsupported gzip compression method")
        }
        val flags = header[3].toInt() and 0xFF
        if (flags and FLAG_RESERVED != 0) {
            throw IOException("reserved gzip flag is set")
        }
        if (flags and FLAG_EXTRA != 0) {
            skipFully(readU16())
        }
        if (flags and FLAG_NAME != 0) skipCString()
        if (flags and FLAG_COMMENT != 0) skipCString()
        if (flags and FLAG_HCRC != 0) skipFully(2)
        memberOpen = true
        return true
    }

    private fun fillInflater() {
        val n = input.read(inBuf)
        if (n < 0) throw EOFException("truncated gzip member")
        inLen = n
        inflater.setInput(inBuf, 0, n)
    }

    private fun finishMember() {
        val remaining = inflater.remaining
        if (remaining > 0) {
            if (remaining > inLen) throw IOException("gzip inflater remaining exceeds input")
            input.unread(inBuf, inLen - remaining, remaining)
        }
        val trailer = ByteArray(GZIP_TRAILER_SIZE)
        readFully(trailer)
        val expectedCrc = le32(trailer, 0)
        val expectedSize = le32(trailer, 4)
        if (crc.value != expectedCrc) throw IOException("gzip crc mismatch")
        if ((produced and 0xFFFFFFFFL) != expectedSize) throw IOException("gzip size mismatch")
        inflater.reset()
        crc.reset()
        produced = 0
        memberOpen = false
    }

    private fun readFully(dst: ByteArray) {
        var off = 0
        while (off < dst.size) {
            val n = input.read(dst, off, dst.size - off)
            if (n < 0) throw EOFException("truncated gzip")
            off += n
        }
    }

    private fun readU16(): Int {
        val bytes = ByteArray(2)
        readFully(bytes)
        return (bytes[0].toInt() and 0xFF) or ((bytes[1].toInt() and 0xFF) shl 8)
    }

    private fun skipFully(count: Int) {
        var left = count
        val buf = ByteArray(minOf(left, INPUT_CHUNK))
        while (left > 0) {
            val n = input.read(buf, 0, minOf(left, buf.size))
            if (n < 0) throw EOFException("truncated gzip header")
            left -= n
        }
    }

    private fun skipCString() {
        while (true) {
            val b = input.read()
            if (b < 0) throw EOFException("truncated gzip header")
            if (b == 0) return
        }
    }

    private fun le32(bytes: ByteArray, off: Int): Long {
        return (bytes[off].toLong() and 0xFF) or
            ((bytes[off + 1].toLong() and 0xFF) shl 8) or
            ((bytes[off + 2].toLong() and 0xFF) shl 16) or
            ((bytes[off + 3].toLong() and 0xFF) shl 24)
    }

    private companion object {
        const val INPUT_CHUNK = 8192
        const val GZIP_HEADER_SIZE = 10
        const val GZIP_TRAILER_SIZE = 8
        const val DEFLATE_METHOD = 8
        const val FLAG_HCRC = 2
        const val FLAG_EXTRA = 4
        const val FLAG_NAME = 8
        const val FLAG_COMMENT = 16
        const val FLAG_RESERVED = 0xE0
    }
}
