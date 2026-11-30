/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.gradle.unitTests

import org.jetbrains.kotlin.cli.common.arguments.K2NativeCompilerArguments
import org.jetbrains.kotlin.cli.common.arguments.parseCommandLineArguments
import org.jetbrains.kotlin.gradle.internal.properties.NativeProperties
import org.jetbrains.kotlin.gradle.internal.properties.nativeProperties
import org.jetbrains.kotlin.gradle.plugin.KotlinCompilerArgumentsProducer.CreateCompilerArgumentsContext.Companion.lenient
import org.jetbrains.kotlin.gradle.targets.native.appendDependenciesUrlOverride
import org.jetbrains.kotlin.gradle.targets.native.dependenciesUrlOverrideArguments
import org.jetbrains.kotlin.gradle.targets.native.konanDependenciesUrlOverrides
import org.jetbrains.kotlin.gradle.tasks.KotlinNativeCompile
import org.jetbrains.kotlin.gradle.tasks.KotlinNativeLink
import org.jetbrains.kotlin.gradle.util.buildProjectWithMPP
import org.jetbrains.kotlin.gradle.util.kotlin
import org.jetbrains.kotlin.gradle.util.propertiesExtension
import org.jetbrains.kotlin.konan.target.Distribution
import org.gradle.api.Project
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KotlinNativeDependenciesUrlTest {

    @Test
    fun `dependenciesUrl is absent when the gradle property is unset`() {
        val project = buildProjectWithMPP()
        assertNull(project.nativeProperties.dependenciesUrl.orNull)
    }

    @Test
    fun `dependenciesUrl uses the trimmed gradle property`() {
        val project = buildProjectWithMPP(
            preApplyCode = {
                propertiesExtension.set(
                    NativeProperties.DEPENDENCIES_URL.name,
                    "  https://mirror.example/native,https://backup.example/native  ",
                )
            }
        )
        assertEquals(
            "https://mirror.example/native,https://backup.example/native",
            project.nativeProperties.dependenciesUrl.get(),
        )
    }

    @Test
    fun `blank dependenciesUrl fails`() {
        val project = buildProjectWithMPP(
            preApplyCode = {
                propertiesExtension.set(NativeProperties.DEPENDENCIES_URL.name, "   ")
            }
        )
        val failure = assertFails {
            project.nativeProperties.dependenciesUrl.orNull
        }
        assertTrue(failure.message.orEmpty().contains(NativeProperties.DEPENDENCIES_URL.name))
    }

    @Test
    fun `Distribution property override replaces dependenciesUrl from konan properties`() {
        val home = Files.createTempDirectory("konan-dependencies-url").toFile()
        try {
            File(home, "konan").mkdirs()
            File(home, "konan/konan.properties").writeText("dependenciesUrl = https://default.example/native\n")
            val overridden = Distribution(
                home.absolutePath,
                propertyOverrides = konanDependenciesUrlOverrides("https://mirror.example/native"),
            )
            assertEquals("https://mirror.example/native", overridden.properties.getProperty("dependenciesUrl"))

            val defaults = Distribution(home.absolutePath)
            assertEquals("https://default.example/native", defaults.properties.getProperty("dependenciesUrl"))
        } finally {
            home.deleteRecursively()
        }
    }

    @Test
    fun `compile and link pass dependenciesUrl to the compiler`() {
        val project = nativeProject("https://mirror.example/native")
        val expected = listOf("-Xoverride-konan-properties=dependenciesUrl=https://mirror.example/native")
        assertEquals(expected, project.compileArguments().overrideFlags())
        assertEquals(expected, project.linkArguments().overrideFlags())
    }

    @Test
    fun `an existing dependenciesUrl compiler argument is left unchanged`() {
        val project = nativeProject("https://gradle.example/native")
        val taskOverride = "-Xoverride-konan-properties=dependenciesUrl=https://task.example/native"
        project.compileTask().compilerOptions.freeCompilerArgs.add(taskOverride)
        project.linkTask().toolOptions.freeCompilerArgs.add(taskOverride)

        assertEquals(listOf(taskOverride), project.compileArguments().overrideFlags())
        assertEquals(listOf(taskOverride), project.linkArguments().overrideFlags())
    }

    @Test
    fun `cinterop receives dependenciesUrl as the next argument`() {
        val args = mutableListOf("-nopack")
        args.appendDependenciesUrlOverride(
            "https://mirror.example/native,https://backup.example/native",
        )
        assertEquals(
            listOf(
                "-nopack",
                "-Xoverride-konan-properties",
                "dependenciesUrl=https://mirror.example/native,https://backup.example/native",
            ),
            args,
        )
    }

    @Test
    fun `dependenciesUrl is appended beside another konan property override`() {
        val existing = listOf("-Xoverride-konan-properties=clangFlags.linux_x64=-cc1")
        val args = existing + dependenciesUrlOverrideArguments(existing, "https://mirror.example/native")
        val parsed = K2NativeCompilerArguments()
        parseCommandLineArguments(args, parsed)
        assertEquals(
            listOf("clangFlags.linux_x64=-cc1", "dependenciesUrl=https://mirror.example/native"),
            parsed.overrideKonanProperties?.toList(),
        )
    }

    private fun nativeProject(dependenciesUrl: String): Project {
        val project = buildProjectWithMPP(
            preApplyCode = {
                propertiesExtension.set(NativeProperties.DEPENDENCIES_URL.name, dependenciesUrl)
            }
        ) {
            kotlin { linuxX64() }
        }
        project.evaluate()
        return project
    }

    private fun Project.compileTask() =
        tasks.named("compileKotlinLinuxX64", KotlinNativeCompile::class.java).get()

    private fun Project.linkTask() =
        tasks.named("linkDebugTestLinuxX64", KotlinNativeLink::class.java).get()

    private fun Project.compileArguments() = compileTask().createCompilerArguments(lenient)

    private fun Project.linkArguments() = linkTask().createCompilerArguments(lenient)

    private fun K2NativeCompilerArguments.overrideFlags(): List<String> =
        freeArgs.filter { it.startsWith("-Xoverride-konan-properties") }
}
