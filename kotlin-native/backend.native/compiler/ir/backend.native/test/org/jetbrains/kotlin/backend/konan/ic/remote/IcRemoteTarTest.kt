/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan.ic.remote

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText

class IcRemoteTarTest {
    @Test
    fun `pack then extract round-trips nested files`(@TempDir dir: Path) {
        val source = dir.resolve("src").createDirectories()
        source.resolve("a.txt").writeText("alpha")
        source.resolve("nested").createDirectories().resolve("b.txt").writeText("beta")

        val archive = dir.resolve("out.tgz").toFile()
        IcRemoteTar.pack(source.toFile(), archive)
        assertTrue(archive.isFile && archive.length() > 0)

        val target = dir.resolve("dst").createDirectories().toFile()
        IcRemoteTar.extract(archive, target)
        assertEquals("alpha", File(target, "a.txt").readText())
        assertEquals("beta", File(target, "nested/b.txt").readText())
    }

    @Test
    fun `pack then extract preserves long path names`(@TempDir dir: Path) {
        val source = dir.resolve("src").createDirectories()
        val longRel = "dir/" + "x".repeat(120) + ".txt"
        val nested = source.resolve(longRel)
        nested.parent.createDirectories()
        nested.writeText("long-name-body")

        val archive = dir.resolve("long.tgz").toFile()
        IcRemoteTar.pack(source.toFile(), archive)
        val target = dir.resolve("dst").createDirectories().toFile()
        IcRemoteTar.extract(archive, target)
        assertEquals("long-name-body", File(target, longRel).readText())
    }

    @Test
    fun `extract refuses path traversal`(@TempDir dir: Path) {
        val evil = dir.resolve("evil.tgz").toFile()
        writeMinimalGzipUstar(evil, name = "../escape.txt", payload = "bad")
        val target = dir.resolve("dst").createDirectories().toFile()
        assertThrows(IOException::class.java) {
            IcRemoteTar.extract(evil, target)
        }
        assertTrue(dir.resolve("escape.txt").toFile().exists().not())
    }

    private fun writeMinimalGzipUstar(outFile: File, name: String, payload: String) {
        java.util.zip.GZIPOutputStream(outFile.outputStream()).use { gzip ->
            val data = payload.toByteArray(Charsets.UTF_8)
            val header = ByteArray(512)
            val nameBytes = name.toByteArray(Charsets.US_ASCII)
            System.arraycopy(nameBytes, 0, header, 0, minOf(nameBytes.size, 100))
            fun put(offset: Int, value: String, length: Int) {
                val b = value.toByteArray(Charsets.US_ASCII)
                System.arraycopy(b, 0, header, offset, minOf(b.size, length))
            }
            put(100, "0000644", 8)
            put(108, "0000000", 8)
            put(116, "0000000", 8)
            put(124, data.size.toString(8).padStart(11, '0') + " ", 12)
            put(136, "00000000000 ", 12)
            header[156] = '0'.code.toByte()
            put(257, "ustar", 6)
            put(263, "00", 2)
            repeat(8) { header[148 + it] = ' '.code.toByte() }
            val checksum = header.fold(0) { acc, b -> acc + (b.toInt() and 0xff) }
            put(148, checksum.toString(8).padStart(6, '0') + "\u0000 ", 8)
            gzip.write(header)
            gzip.write(data)
            val pad = ((512 - (data.size % 512)) % 512)
            if (pad > 0) gzip.write(ByteArray(pad))
            gzip.write(ByteArray(1024))
        }
    }
}
