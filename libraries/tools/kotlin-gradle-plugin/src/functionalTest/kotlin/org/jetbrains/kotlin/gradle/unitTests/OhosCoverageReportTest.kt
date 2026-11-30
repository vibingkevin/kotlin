/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

@file:OptIn(org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi::class)

package org.jetbrains.kotlin.gradle.unitTests

import org.gradle.api.GradleException
import org.jetbrains.kotlin.gradle.plugin.mpp.NativeBuildType
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.SharedLibrary
import org.jetbrains.kotlin.gradle.targets.native.tasks.OhosCoverageReport
import org.jetbrains.kotlin.gradle.targets.native.tasks.selectOhosCoverageDevice
import org.jetbrains.kotlin.gradle.targets.native.tasks.requireLlvmCoverageTool
import org.jetbrains.kotlin.gradle.targets.native.tasks.requireOhosCoverageProfile
import org.jetbrains.kotlin.gradle.targets.native.tasks.retrieveOhosCoverageProfile
import org.jetbrains.kotlin.gradle.targets.native.tasks.ohosElfBuildId
import org.jetbrains.kotlin.gradle.targets.native.tasks.ohosProfileBinaryIds
import org.jetbrains.kotlin.gradle.targets.native.tasks.selectOhosCoverageBinaries
import org.jetbrains.kotlin.gradle.util.buildProjectWithMPP
import org.jetbrains.kotlin.gradle.util.kotlin
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.test.assertSame
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class OhosCoverageReportTest {
    @TempDir
    lateinit var temporaryDirectory: File

    @Test
    fun `profile build IDs select tested binaries without mixing debug and release`() {
        fun binary(name: String, id: Byte): File {
            val bytes = ByteBuffer.allocate(140).order(ByteOrder.LITTLE_ENDIAN)
            bytes.putInt(0, 0x464c457f)
            bytes.put(4, 2)
            bytes.put(5, 1)
            bytes.putLong(32, 64)
            bytes.putShort(54, 56)
            bytes.putShort(56, 1)
            bytes.putInt(64, 4) // PT_NOTE
            bytes.putLong(72, 120)
            bytes.putLong(96, 20)
            bytes.putInt(120, 4)
            bytes.putInt(124, 4)
            bytes.putInt(128, 3) // NT_GNU_BUILD_ID
            bytes.putInt(132, 0x00554e47)
            repeat(4) { bytes.put(136 + it, id) }
            return temporaryDirectory.resolve(name).apply { writeBytes(bytes.array()) }
        }
        val debug = binary("debug.so", 1)
        val release = binary("release.so", 2)
        val copy = temporaryDirectory.resolve("copy.so").apply { debug.copyTo(this) }
        val ids = ohosProfileBinaryIds("Total functions: 2\nBinary IDs: \n01010101\n")
        assertEquals(setOf("01010101"), ids)
        assertEquals("02020202", ohosElfBuildId(release))
        assertEquals(listOf(debug), selectOhosCoverageBinaries(listOf(debug, release, copy), null, ids))
        assertEquals(listOf(debug, release), selectOhosCoverageBinaries(listOf(debug, release), null, ids + "02020202"))
        assertFailsWith<GradleException> { selectOhosCoverageBinaries(listOf(release), null, ids) }
        assertFailsWith<GradleException> { selectOhosCoverageBinaries(listOf(debug, release), null, emptySet()) }
        assertEquals(listOf(release), selectOhosCoverageBinaries(listOf(debug, release), release.path, emptySet()))
        assertEquals(listOf(debug), selectOhosCoverageBinaries(listOf(debug), null, emptySet()))
        assertEquals(null, ohosElfBuildId(temporaryDirectory.resolve("invalid.so").apply { writeText("not ELF") }))
    }

    @Test
    fun `OHOS report uses conventions and does not rebuild the tested binary`() {
        val project = buildProjectWithMPP()
        project.kotlin {
            ohosArm64().binaries.sharedLib(listOf(NativeBuildType.DEBUG)) { freeCompilerArgs += "-Xcoverage" }
            ohosX64()
            linuxX64()
        }
        project.evaluate()
        val report = project.tasks.getByName("reportOhosArm64Coverage") as OhosCoverageReport
        assertEquals(project.layout.buildDirectory.dir("reports/coverage/ohosArm64").get(), report.reportDirectory.get())
        assertTrue(report.taskDependencies.getDependencies(report).none { it.name.startsWith("link") })
        assertTrue(project.tasks.findByName("reportLinuxX64Coverage") == null)
        val x64Report = project.tasks.getByName("reportOhosX64Coverage") as OhosCoverageReport
        assertEquals(project.layout.buildDirectory.dir("reports/coverage/ohosX64").get(), x64Report.reportDirectory.get())
        project.kotlin {
            val target = targets.getByName("ohosArm64") as KotlinNativeTarget
            val args = target.binaries.filterIsInstance<SharedLibrary>().single().freeCompilerArgs
            assertContains(args, "-Xcoverage")
            // Leave the path to the compiler default; never override an explicit user path.
            assertTrue(args.none { it.startsWith("-Xcoverage-file=") })
        }
    }

    @Test
    fun `pull requires bundle name before running external commands`() {
        val project = buildProjectWithMPP()
        project.kotlin { ohosArm64() }
        project.evaluate()
        val report = project.tasks.getByName("reportOhosArm64Coverage") as OhosCoverageReport
        report.pull = true
        val failure = assertFailsWith<GradleException> { report.generateReport() }
        assertContains(failure.message.orEmpty(), "-PohosCoverage.bundleName")
    }

    @Test
    fun `multiple devices require explicit selection and preserve connected device validation`() {
        val devices = listOf("device-one", "device-two")
        val failure = assertFailsWith<GradleException> { selectOhosCoverageDevice(devices, null) }
        assertEquals("Multiple OHOS devices are connected. Specify a device ID with '-PohosCoverage.deviceId=<device-id>'.", failure.message)
        assertEquals("device-two", selectOhosCoverageDevice(devices, "device-two"))
        assertEquals("device-one", selectOhosCoverageDevice(listOf("device-one"), null))
        assertFailsWith<GradleException> { selectOhosCoverageDevice(devices, "disconnected") }
        assertContains(assertFailsWith<GradleException> { selectOhosCoverageDevice(emptyList(), null) }.message.orEmpty(), "No OHOS device")
    }

    @Test
    fun `failed transfer reports device path and preserves HDC diagnostics`() {
        val path = "/data/storage/el2/base/haps/entry/files/coverage/coverage.profraw"
        val cause = GradleException("hdc -t device-one file recv -b com.example.demo: Permission denied")
        val failure = assertFailsWith<GradleException> { retrieveOhosCoverageProfile(path) { throw cause } }
        assertEquals("Failed to retrieve the coverage profile from '$path'. Verify that the app has completed testing and flushed the profile, and that the device path is accessible.", failure.message)
        assertSame(cause, failure.cause)
    }

    @Test
    fun `missing or empty profiles stop report generation`() {
        val profile = temporaryDirectory.resolve("coverage.profraw")
        val expected = "The retrieved coverage profile is missing or empty: '$profile'. Run the test and flush coverage data before generating the report."
        assertEquals(expected, assertFailsWith<GradleException> { requireOhosCoverageProfile(profile) }.message)
        profile.writeBytes(byteArrayOf())
        assertEquals(expected, assertFailsWith<GradleException> { requireOhosCoverageProfile(profile) }.message)
        profile.writeBytes(byteArrayOf(1))
        requireOhosCoverageProfile(profile)
    }

    @Test
    fun `missing LLVM tools identify the tool and retain the resolved path`() {
        for (tool in listOf("llvm-profdata", "llvm-cov")) {
            val path = temporaryDirectory.resolve(tool)
            val failure = assertFailsWith<GradleException> { requireLlvmCoverageTool(path, tool) }
            assertEquals("Required LLVM coverage tool '$tool' was not found. Configure the LLVM tool path or install a compatible LLVM toolchain.", failure.message)
            assertContains(failure.cause?.message.orEmpty(), path.absolutePath)
        }
    }
}
