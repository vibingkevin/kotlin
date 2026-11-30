/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

@file:OptIn(org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi::class)

package org.jetbrains.kotlin.gradle.unitTests

import org.gradle.api.GradleException
import org.jetbrains.kotlin.gradle.targets.native.tasks.OhosCoverageReport
import org.jetbrains.kotlin.gradle.targets.native.tasks.ohosElfBuildId
import org.jetbrains.kotlin.gradle.targets.native.tasks.ohosProfileBinaryIds
import org.jetbrains.kotlin.gradle.targets.native.tasks.selectOhosCoverageBinaries
import org.jetbrains.kotlin.gradle.unitTests.utils.MockKonanHomeExtension
import org.jetbrains.kotlin.gradle.util.buildProjectWithMPP
import org.jetbrains.kotlin.gradle.util.kotlin
import org.jetbrains.kotlin.konan.target.Distribution
import org.jetbrains.kotlin.konan.target.KonanTarget
import org.jetbrains.kotlin.konan.target.loadConfigurables
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.extension.RegisterExtension
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Runs [OhosCoverageReport.generateReport] against scripted `llvm-profdata`, `llvm-cov` and `hdc` executables, and
 * feeds [ohosElfBuildId] with hand-assembled ELF files, so every failure mode of the reporting path is observable
 * without a device or an LLVM toolchain.
 */
class OhosCoverageReportExecutionTest {
    @TempDir
    lateinit var directory: File

    @RegisterExtension
    val mockKonan = MockKonanHomeExtension()

    // ---- ELF fixtures ----

    private fun note(type: Int, name: ByteArray, description: ByteArray, nameSize: Int = name.size, descriptionSize: Int = description.size): ByteArray {
        fun padded(size: Int) = (size + 3) and -4
        val buffer = ByteBuffer.allocate(12 + padded(name.size) + padded(description.size)).order(ByteOrder.LITTLE_ENDIAN)
        buffer.putInt(nameSize).putInt(descriptionSize).putInt(type)
        buffer.position(12)
        buffer.put(name)
        buffer.position(12 + padded(name.size))
        buffer.put(description)
        return buffer.array()
    }

    private val gnu = byteArrayOf(0x47, 0x4e, 0x55, 0)
    private fun buildId(vararg bytes: Int) = note(3, gnu, ByteArray(bytes.size) { bytes[it].toByte() })

    /** Header + one program header per [segments] entry (type to payload) followed by the payloads. */
    private fun elf(
        segments: List<Pair<Int, ByteArray>>,
        magic: Int = 0x464c457f,
        elfClass: Int = 2,
        endian: Int = 1,
        entrySize: Int = 56,
        count: Int = segments.size,
        payloadOffsetShift: Long = 0,
        sizeOverride: Long? = null,
    ): ByteArray {
        val tableEnd = 64 + 56 * segments.size
        val total = tableEnd + segments.sumOf { it.second.size }
        val buffer = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
        buffer.putInt(0, magic)
        buffer.put(4, elfClass.toByte())
        buffer.put(5, endian.toByte())
        buffer.putLong(32, 64)
        buffer.putShort(54, entrySize.toShort())
        buffer.putShort(56, count.toShort())
        var payload = tableEnd.toLong()
        segments.forEachIndexed { index, (type, data) ->
            val entry = 64 + 56 * index
            buffer.putInt(entry, type)
            buffer.putLong(entry + 8, payload + payloadOffsetShift)
            buffer.putLong(entry + 32, sizeOverride ?: data.size.toLong())
            buffer.position(payload.toInt())
            buffer.put(data)
            payload += data.size
        }
        return buffer.array()
    }

    private fun file(name: String, bytes: ByteArray) = File(directory, name).apply { writeBytes(bytes) }

    @Test
    fun `build id is read from a GNU note`() {
        assertEquals("0a0bff10", ohosElfBuildId(file("a", elf(listOf(4 to buildId(0x0a, 0x0b, 0xff, 0x10))))))
        // Descriptions that are not a multiple of four bytes are padded.
        assertEquals("010203", ohosElfBuildId(file("b", elf(listOf(4 to buildId(1, 2, 3))))))
    }

    @Test
    fun `build id lookup skips unrelated notes and segments`() {
        val other = note(1, byteArrayOf(0x41, 0x42, 0x43, 0), byteArrayOf(9, 9, 9, 9))
        assertEquals("aabb", ohosElfBuildId(file("a", elf(listOf(4 to (other + buildId(0xaa, 0xbb)))))))
        assertEquals("cc", ohosElfBuildId(file("b", elf(listOf(1 to ByteArray(16), 4 to other, 4 to buildId(0xcc))))))
        assertNull(ohosElfBuildId(file("c", elf(listOf(1 to ByteArray(32))))))
        // A build-id typed note with a foreign owner name is not a GNU build id.
        assertNull(ohosElfBuildId(file("d", elf(listOf(4 to note(3, byteArrayOf(0x41, 0x42, 0x43, 0), byteArrayOf(1, 2, 3, 4)))))))
        // An empty description is not a build id.
        assertNull(ohosElfBuildId(file("e", elf(listOf(4 to note(3, gnu, ByteArray(0)))))))
    }

    @Test
    fun `build id lookup rejects files that are not little endian ELF64`() {
        val valid = elf(listOf(4 to buildId(1, 2, 3, 4)))
        assertNull(ohosElfBuildId(file("short", ByteArray(32))))
        assertNull(ohosElfBuildId(file("magic", elf(listOf(4 to buildId(1)), magic = 0x12345678))))
        assertNull(ohosElfBuildId(file("elf32", elf(listOf(4 to buildId(1)), elfClass = 1))))
        assertNull(ohosElfBuildId(file("big", elf(listOf(4 to buildId(1)), endian = 2))))
        assertNull(ohosElfBuildId(file("entry", elf(listOf(4 to buildId(1)), entrySize = 40))))
        assertEquals("01020304", ohosElfBuildId(file("valid", valid)))
    }

    @Test
    fun `build id lookup tolerates corrupt program headers and notes`() {
        // More program headers than the file holds.
        assertNull(ohosElfBuildId(file("count", elf(listOf(1 to ByteArray(16)), count = 500))))
        // Note segments that are too small, too large, or point outside of the file are skipped.
        assertNull(ohosElfBuildId(file("tiny", elf(listOf(4 to ByteArray(4))))))
        assertNull(ohosElfBuildId(file("huge", elf(listOf(4 to buildId(1)), sizeOverride = 2L * 1024 * 1024))))
        assertNull(ohosElfBuildId(file("outside", elf(listOf(4 to buildId(1)), payloadOffsetShift = 1_000_000))))
        // Negative sizes stop the walk, as do sizes beyond the segment.
        assertNull(ohosElfBuildId(file("negative", elf(listOf(4 to note(3, gnu, ByteArray(4), nameSize = -1))))))
        assertNull(ohosElfBuildId(file("negativeDescription", elf(listOf(4 to note(3, gnu, ByteArray(4), descriptionSize = -1))))))
        assertNull(ohosElfBuildId(file("overflow", elf(listOf(4 to note(3, gnu, ByteArray(4), descriptionSize = 4096))))))
    }

    @Test
    fun `binary selection reports the tested candidates`() {
        val release = file("release.so", elf(listOf(4 to buildId(2, 2, 2, 2))))
        val ids = ohosProfileBinaryIds("noise\nBinary IDs:\n02020202\nnot-hex\n02020202")
        assertEquals(setOf("02020202"), ids)
        assertEquals(emptySet(), ohosProfileBinaryIds("Total functions: 1"))
        val missing = assertFailsWith<GradleException> { selectOhosCoverageBinaries(listOf(File(directory, "none.so")), null, ids) }
        assertContains(missing.message.orEmpty(), "No existing OHOS coverage binary was found")
        val noIds = assertFailsWith<GradleException> { selectOhosCoverageBinaries(listOf(release, file("other.so", ByteArray(100))), null, emptySet()) }
        assertContains(noIds.message.orEmpty(), "or specify -PohosCoverage.binary=<path>")
        val mismatch = assertFailsWith<GradleException> { selectOhosCoverageBinaries(listOf(release), null, setOf("ffffffff")) }
        assertTrue(!mismatch.message.orEmpty().contains("or specify -PohosCoverage.binary"))
        assertEquals(listOf(release), selectOhosCoverageBinaries(listOf(release, release), null, ids))
    }

    // ---- scripted report execution ----

    private var counter = 0

    private inner class Scenario(
        var profdata: String = "merge) echo indexed > \"\$4\" ;;\n  show) printf 'Binary IDs:\\n01010101\\n' ;;",
        var cov: String = "for a in \"\$@\"; do case \"\$a\" in -output-dir=*) d=\"\${a#-output-dir=}\";; esac; done\nmkdir -p \"\$d\"; echo html > \"\$d/index.html\"",
        var hdc: String = "case \"\$*\" in\n  \"list targets\") printf '[Info]\\n\\n[Empty]\\nserial-1\\n' ;;\n  *\"file recv\"*) for last; do :; done; echo profile > \"\$last\" ;;\nesac",
        val installTools: Boolean = true,
    ) {
        val data = File(directory, "konan-data-${counter++}").apply { mkdirs() }
        val reports = File(directory, "reports")
        val binary: File = file("tested.so", elf(listOf(4 to buildId(1, 1, 1, 1))))
        val hdcFile = File(directory, "hdc")
        val report: OhosCoverageReport

        init {
            mockKonan.setup()
            // The OHOS LLVM toolchain is an external dependency that the repository's konan.properties leaves undefined.
            val properties = File(mockKonan.konanHome, "konan/konan.properties")
            if ("llvmOhos.macos_arm64 =" !in properties.readText()) {
                properties.appendText(
                    "\n" + listOf("mingw_x64", "macos_x64", "macos_arm64", "linux_x64").joinToString("\n") { "llvmOhos.$it = llvm-ohos-fake" } + "\n"
                )
            }
            val project = buildProjectWithMPP()
            project.kotlin { ohosArm64() }
            project.evaluate()
            report = project.tasks.getByName("reportOhosArm64Coverage") as OhosCoverageReport
            report.nativeHome.set(mockKonan.konanHome)
            report.konanDataDirectory.set(data.absolutePath)
            report.konanTargetName.set("ohos_arm64")
            report.reportDirectory.set(reports)
            report.sourceDirectory.set(directory)
            report.binaryPaths.set(listOf(binary.absolutePath))
            report.hdcExecutable.set(hdcFile.absolutePath)
            val distribution = Distribution(mockKonan.konanHome.absolutePath, konanDataDir = data.absolutePath)
            val llvmBin = File(loadConfigurables(KonanTarget.OHOS_ARM64, distribution.properties, distribution.dependenciesDir).absoluteLlvmHome, "bin")
            if (installTools) {
                script(File(llvmBin, "llvm-profdata"), "case \"\$1\" in\n  $profdata\nesac")
                script(File(llvmBin, "llvm-cov"), cov)
            }
            script(hdcFile, hdc)
        }

        fun script(target: File, body: String) {
            target.parentFile.mkdirs()
            target.writeText("#!/bin/sh\n$body\n")
            target.setExecutable(true)
        }

        fun llvm(tool: String, body: String) {
            val distribution = Distribution(mockKonan.konanHome.absolutePath, konanDataDir = data.absolutePath)
            val llvmBin = File(loadConfigurables(KonanTarget.OHOS_ARM64, distribution.properties, distribution.dependenciesDir).absoluteLlvmHome, "bin")
            script(File(llvmBin, tool), body)
        }

        fun profile() = File(reports, "coverage.profraw").apply { parentFile.mkdirs(); writeText("raw") }
    }

    private fun requirePosix() = assumeFalse(System.getProperty("os.name").startsWith("Windows"), "Scripted tools need a POSIX shell")

    @Test
    fun `report is generated from an existing profile`() {
        requirePosix()
        val scenario = Scenario()
        scenario.profile()
        scenario.report.generateReport()
        assertTrue(File(scenario.reports, "index.html").isFile)
        assertTrue(File(scenario.reports, "coverage.profdata").isFile)
    }

    @Test
    fun `report with several matching binaries passes them as objects`() {
        requirePosix()
        val scenario = Scenario()
        val second = file("second.so", elf(listOf(4 to buildId(2, 2, 2, 2))))
        scenario.profile()
        scenario.report.binaryPaths.set(listOf(scenario.binary.absolutePath, second.absolutePath))
        scenario.llvm("llvm-profdata", "case \"\$1\" in\n  merge) echo indexed > \"\$4\" ;;\n  show) printf 'Binary IDs:\\n01010101\\n02020202\\n' ;;\nesac")
        scenario.llvm("llvm-cov", "case \"\$*\" in *-object=*) ;; *) exit 5 ;; esac\nfor a in \"\$@\"; do case \"\$a\" in -output-dir=*) d=\"\${a#-output-dir=}\";; esac; done\nmkdir -p \"\$d\"; echo html > \"\$d/index.html\"")
        scenario.report.generateReport()
        assertTrue(File(scenario.reports, "index.html").isFile)
    }

    @Test
    fun `report pulls the profile from the only connected device`() {
        requirePosix()
        val scenario = Scenario()
        scenario.profile()
        scenario.report.pull = true
        scenario.report.bundleName.set(" com.example.app ")
        scenario.report.generateReport()
        assertEquals("profile", File(scenario.reports, "coverage.profraw").readText().trim())
    }

    @Test
    fun `report pull honours the configured device and reports unreachable transfers`() {
        requirePosix()
        val scenario = Scenario()
        scenario.report.pull = true
        scenario.report.bundleName.set("com.example.app")
        scenario.report.deviceId.set("serial-1")
        scenario.report.generateReport()
        assertTrue(File(scenario.reports, "index.html").isFile)

        scenario.report.deviceId.set("other-device")
        assertContains(assertFailsWith<GradleException> { scenario.report.generateReport() }.message.orEmpty(), "is not connected")

        scenario.script(scenario.hdcFile, "case \"\$*\" in\n  \"list targets\") echo serial-1 ;;\n  *) echo '[Fail]permission denied' ;;\nesac")
        scenario.report.deviceId.set("serial-1")
        val failure = assertFailsWith<GradleException> { scenario.report.generateReport() }
        assertContains(failure.message.orEmpty(), "Failed to retrieve the coverage profile")
        assertContains(failure.cause?.message.orEmpty(), "permission denied")
    }

    @Test
    fun `report pull fails when no device is listed`() {
        requirePosix()
        val scenario = Scenario(hdc = "echo '[Empty]'")
        scenario.report.pull = true
        scenario.report.bundleName.set("com.example.app")
        assertContains(assertFailsWith<GradleException> { scenario.report.generateReport() }.message.orEmpty(), "No OHOS device is connected")
    }

    @Test
    fun `report fails when the profile is missing or the tools are unavailable`() {
        requirePosix()
        val missingProfile = Scenario()
        assertContains(assertFailsWith<GradleException> { missingProfile.report.generateReport() }.message.orEmpty(), "missing or empty")

        val missingTools = Scenario(installTools = false)
        missingTools.profile()
        assertContains(assertFailsWith<GradleException> { missingTools.report.generateReport() }.message.orEmpty(), "llvm-profdata")
    }

    @Test
    fun `report fails when the output directory cannot be created`() {
        requirePosix()
        val scenario = Scenario()
        val blocker = file("blocker", ByteArray(1))
        scenario.report.reportDirectory.set(File(blocker, "nested"))
        assertContains(assertFailsWith<GradleException> { scenario.report.generateReport() }.message.orEmpty(), "Cannot create coverage report directory")
    }

    @Test
    fun `report surfaces failing tools and unexpected tool output`() {
        requirePosix()
        val scenario = Scenario()
        scenario.profile()

        scenario.llvm("llvm-profdata", "echo 'warning: odd record'; case \"\$1\" in\n  merge) echo indexed > \"\$4\" ;;\n  show) printf 'Binary IDs:\\n01010101\\n' ;;\nesac")
        scenario.report.generateReport()

        scenario.llvm("llvm-profdata", "echo failed; exit 3")
        val failed = assertFailsWith<GradleException> { scenario.report.generateReport() }
        assertContains(failed.message.orEmpty(), "Coverage command failed (exit 3)")

        scenario.llvm("llvm-profdata", "case \"\$1\" in\n  merge) echo indexed > \"\$4\" ;;\n  show) printf 'Binary IDs:\\n01010101\\n' ;;\nesac")
        scenario.llvm("llvm-cov", "exit 0")
        assertContains(assertFailsWith<GradleException> { scenario.report.generateReport() }.message.orEmpty(), "did not produce the expected HTML report")

        scenario.report.hdcExecutable.set(File(directory, "missing-hdc").absolutePath)
        scenario.report.pull = true
        scenario.report.bundleName.set("com.example.app")
        assertContains(assertFailsWith<GradleException> { scenario.report.generateReport() }.message.orEmpty(), "Could not execute")
    }
}
