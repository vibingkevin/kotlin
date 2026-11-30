/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan.ic.remote

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

internal object IcRemoteTar {
    /** Caps a single tar entry so a corrupt/malicious header cannot OOM the compiler. */
    private const val MAX_ENTRY_BYTES = 512L * 1024 * 1024
    fun pack(sourceDir: File, archive: File) {
        archive.parentFile?.mkdirs()
        GZIPOutputStream(FileOutputStream(archive)).use { gzip ->
            val files = sourceDir.walkTopDown().filter { it.isFile }.sortedBy { it.relativeTo(sourceDir).invariantSeparatorsPath }.toList()
            for (file in files) {
                val name = file.relativeTo(sourceDir).invariantSeparatorsPath
                writeFileEntry(gzip, name, file)
            }
            gzip.write(ByteArray(1024)) // two zero blocks
        }
    }

    fun extract(archive: File, targetDir: File) {
        targetDir.mkdirs()
        GZIPInputStream(FileInputStream(archive)).use { gzip ->
            var pendingName: String? = null
            while (true) {
                val header = ByteArray(512)
                if (!readFully(gzip, header) || header.all { it == 0.toByte() }) break
                val size = header.copyOfRange(124, 136).toString(Charsets.US_ASCII).trim('\u0000', ' ').toLong(8)
                if (size < 0 || size > MAX_ENTRY_BYTES) {
                    throw IOException("Invalid tar entry size: $size")
                }
                val type = header[156].toInt().toChar()
                val rawName = header.copyOfRange(0, 100).toString(Charsets.US_ASCII).trim('\u0000')
                val data = ByteArray(size.toInt())
                if (size > 0) readFully(gzip, data)
                skipPadding(gzip, size)
                if (type == 'L') {
                    pendingName = data.toString(Charsets.UTF_8).trim('\u0000')
                    continue
                }
                val name = pendingName ?: rawName
                pendingName = null
                val out = resolveSafeChild(targetDir, name)
                if (type == '5') {
                    out.mkdirs()
                } else if (type == '0' || type == '\u0000') {
                    out.parentFile?.mkdirs()
                    out.writeBytes(data)
                }
            }
        }
    }

    private fun resolveSafeChild(targetDir: File, name: String): File {
        val out = File(targetDir, name)
        val targetCanonical = targetDir.canonicalFile
        val outCanonical = out.canonicalFile
        val prefix = targetCanonical.path.let { if (it.endsWith(File.separator)) it else it + File.separator }
        if (outCanonical != targetCanonical && !outCanonical.path.startsWith(prefix)) {
            throw java.io.IOException("Refusing to extract '$name' outside of ${targetDir.path}")
        }
        return out
    }

    private fun writeFileEntry(out: java.io.OutputStream, name: String, file: File) {
        val data = file.readBytes()
        if (name.length > 100) {
            val longNameBytes = (name + "\u0000").toByteArray(Charsets.UTF_8)
            writeHeader(out, "././@LongLink", longNameBytes.size.toLong(), type = 'L')
            out.write(longNameBytes)
            writePadding(out, longNameBytes.size.toLong())
        }
        writeHeader(out, name.take(100), data.size.toLong(), type = '0')
        out.write(data)
        writePadding(out, data.size.toLong())
    }

    private fun writeHeader(out: java.io.OutputStream, name: String, size: Long, type: Char) {
        val header = ByteArray(512)
        putString(header, 0, name, 100)
        putString(header, 100, "0000644", 8)
        putString(header, 108, "0000000", 8)
        putString(header, 116, "0000000", 8)
        putString(header, 124, size.toString(8).padStart(11, '0') + " ", 12)
        putString(header, 136, (System.currentTimeMillis() / 1000).toString(8).padStart(11, '0') + " ", 12)
        header[156] = type.code.toByte()
        putString(header, 257, "ustar", 6)
        putString(header, 263, "00", 2)
        repeat(8) { header[148 + it] = ' '.code.toByte() }
        val checksum = header.fold(0) { acc, b -> acc + (b.toInt() and 0xff) }
        putString(header, 148, checksum.toString(8).padStart(6, '0') + "\u0000 ", 8)
        out.write(header)
    }

    private fun putString(dest: ByteArray, offset: Int, value: String, length: Int) {
        val bytes = value.toByteArray(Charsets.US_ASCII)
        val n = minOf(bytes.size, length)
        System.arraycopy(bytes, 0, dest, offset, n)
    }

    private fun writePadding(out: java.io.OutputStream, size: Long) {
        val pad = ((512 - (size % 512)) % 512).toInt()
        if (pad > 0) out.write(ByteArray(pad))
    }

    private fun skipPadding(input: java.io.InputStream, size: Long) {
        val pad = ((512 - (size % 512)) % 512).toInt()
        if (pad > 0) input.skip(pad.toLong())
    }

    private fun readFully(input: java.io.InputStream, buffer: ByteArray): Boolean {
        var off = 0
        while (off < buffer.size) {
            val n = input.read(buffer, off, buffer.size - off)
            if (n <= 0) return off > 0 && off == buffer.size
            off += n
        }
        return true
    }
}
