/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.gradle.targets.native.tasks

import org.gradle.api.GradleException
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal fun ohosProfileBinaryIds(diagnostic: String): Set<String> = diagnostic.lineSequence()
    .dropWhile { it.trim() != "Binary IDs:" }.drop(1).map { it.trim().lowercase() }
    .takeWhile { it.matches(Regex("[0-9a-f]+")) }.toSet()

internal fun selectOhosCoverageBinaries(paths: List<File>, explicitPath: String?, profileIds: Set<String>): List<File> {
    val candidates = (explicitPath?.let { listOf(File(it)) } ?: paths)
        .filter { it.isFile }.distinctBy { it.canonicalPath }
    if (candidates.isEmpty()) throw GradleException(
        "No existing OHOS coverage binary was found. Preserve the tested .so or specify -PohosCoverage.binary=<path>.")
    val identified = candidates.map { it to ohosElfBuildId(it) }
    val matching = identified.filter { it.second in profileIds }.distinctBy { it.second }.map { it.first }
    if (matching.isNotEmpty()) return matching
    // Older profiling runtimes may omit build IDs. An explicit file or a single
    // existing candidate remains usable, but never guess Debug/Release by timestamp.
    if (profileIds.isEmpty() && candidates.size == 1) return candidates
    throw GradleException(
        "Could not identify the tested OHOS binary from the profile's build IDs. " +
                "Preserve the matching build outputs" +
                (if (profileIds.isEmpty()) " or specify -PohosCoverage.binary=<path>" else "") +
                ". Candidates: $candidates")
}

/** Both supported OHOS architectures use ELF64 little-endian files. Read only PT_NOTE segments. */
internal fun ohosElfBuildId(binary: File): String? = RandomAccessFile(binary, "r").use { file ->
    if (file.length() < 64) return null
    fun read(offset: Long, size: Int): ByteBuffer? {
        if (offset < 0 || size < 0 || offset > file.length() - size) return null
        val bytes = ByteArray(size)
        file.seek(offset)
        file.readFully(bytes)
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    }
    val header = read(0, 64) ?: return null
    if (header.getInt(0) != 0x464c457f || header.get(4).toInt() != 2 || header.get(5).toInt() != 1) return null
    val table = header.getLong(32)
    val entrySize = header.getShort(54).toInt() and 0xffff
    val count = header.getShort(56).toInt() and 0xffff
    if (entrySize < 56) return null
    for (index in 0 until count) {
        val entry = read(table + index.toLong() * entrySize, 56) ?: return null
        if (entry.getInt(0) != 4) continue // PT_NOTE
        val offset = entry.getLong(8)
        val size = entry.getLong(32)
        // Notes are small; bound allocation even for corrupt or unrelated input files.
        if (size !in 12..(1024 * 1024).toLong()) continue
        val notes = read(offset, size.toInt()) ?: continue
        while (notes.remaining() >= 12) {
            val nameSize = notes.int
            val descriptionSize = notes.int
            val type = notes.int
            if (nameSize < 0 || descriptionSize < 0) break
            val paddedName = (nameSize.toLong() + 3) and -4L
            val paddedDescription = (descriptionSize.toLong() + 3) and -4L
            if (paddedName + paddedDescription > notes.remaining()) break
            val nameStart = notes.position()
            val descriptionStart = nameStart + paddedName.toInt()
            if (type == 3 && nameSize == 4 && notes.getInt(nameStart) == 0x00554e47 && descriptionSize > 0) {
                return (0 until descriptionSize).joinToString("") {
                    (notes.get(descriptionStart + it).toInt() and 0xff).toString(16).padStart(2, '0')
                }
            }
            notes.position(descriptionStart + paddedDescription.toInt())
        }
    }
    null
}
