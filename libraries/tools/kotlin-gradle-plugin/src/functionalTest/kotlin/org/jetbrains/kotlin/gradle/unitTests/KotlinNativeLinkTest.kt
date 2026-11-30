/*
 * Copyright 2010-2024 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.gradle.unitTests

import org.gradle.api.internal.tasks.DefaultTaskContainer
import org.gradle.api.tasks.TaskInstantiationException
import org.jetbrains.kotlin.gradle.dependencyResolutionTests.mavenCentralCacheRedirector
import org.jetbrains.kotlin.gradle.dependencyResolutionTests.kotlinBuildDeps
import org.jetbrains.kotlin.gradle.tasks.KotlinNativeLink
import org.jetbrains.kotlin.gradle.targets.native.tasks.copyOhosLibCrt
import org.jetbrains.kotlin.gradle.plugin.KotlinCompilerArgumentsProducer.CreateCompilerArgumentsContext.Companion.lenient
import org.jetbrains.kotlin.gradle.targets.native.tasks.pgoProfileUsePaths
import org.jetbrains.kotlin.gradle.targets.native.tasks.resolvePgoProfileUseArgument
import org.jetbrains.kotlin.gradle.targets.native.tasks.resolvePgoProfileUseBinaryOptions
import org.jetbrains.kotlin.gradle.targets.native.tasks.resolvePgoProfileUsePath
import org.jetbrains.kotlin.gradle.targets.native.tasks.shouldCopyOhosLibCrt
import org.jetbrains.kotlin.gradle.util.buildProject
import org.jetbrains.kotlin.gradle.util.buildProjectWithMPP
import org.jetbrains.kotlin.gradle.util.kotlin
import org.jetbrains.kotlin.konan.target.KonanTarget
import org.jetbrains.kotlin.util.assertThrows
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KotlinNativeLinkTest {

    @Test
    fun `copies libcrt by explicit CRT emitRuntime stdlib and outputModule rules`() {
        val cmc = listOf("-Xbinary=gc=cmc")

        assertTrue(shouldCopyOhosLibCrt(KonanTarget.OHOS_ARM64, emptyMap(), cmc))
        assertTrue(
            shouldCopyOhosLibCrt(
                KonanTarget.OHOS_ARM64,
                emptyMap(),
                cmc + "-Xbinary=emitRuntime=true",
            )
        )
        assertFalse(
            shouldCopyOhosLibCrt(
                KonanTarget.OHOS_ARM64,
                emptyMap(),
                cmc + "-Xbinary=outputModule=kn",
            )
        )
        assertTrue(
            shouldCopyOhosLibCrt(
                KonanTarget.OHOS_ARM64,
                emptyMap(),
                cmc + listOf("-Xbinary=outputModule=kn", "-Xbinary=emitRuntime=true"),
            )
        )
        assertFalse(shouldCopyOhosLibCrt(KonanTarget.OHOS_ARM64, emptyMap(), emptyList()))
        assertFalse(shouldCopyOhosLibCrt(KonanTarget.OHOS_X64, emptyMap(), cmc))
        assertFalse(
            shouldCopyOhosLibCrt(
                KonanTarget.OHOS_ARM64,
                emptyMap(),
                cmc + "-Xbinary=emitStdlib=true",
            )
        )
    }

    @Test
    fun `uses final free compiler arguments for CMC and modular link options`() {
        assertTrue(
            shouldCopyOhosLibCrt(
                KonanTarget.OHOS_ARM64,
                mapOf("gc" to "cms"),
                listOf("-Xbinary=gc=cmc", "-Xbinary=emitRuntime=true"),
            )
        )
        assertTrue(
            shouldCopyOhosLibCrt(
                KonanTarget.OHOS_ARM64,
                mapOf("gc" to "cmc", "outputModule" to "kn"),
                listOf("-Xbinary=emitRuntime=true"),
            )
        )
        assertFalse(
            shouldCopyOhosLibCrt(
                KonanTarget.OHOS_ARM64,
                mapOf("gc" to "cmc"),
                listOf("-Xbinary=gc=cms"),
            )
        )
    }

    @Test
    fun `copies libcrt into the link output directory`() {
        val temporaryDirectory = Files.createTempDirectory("ohos-libcrt")
        try {
            val source = temporaryDirectory.resolve("native/libcrt.so").toFile().apply {
                parentFile.mkdirs()
                writeText("CRT runtime")
            }
            val outputDirectory = temporaryDirectory.resolve("build/bin/ohosArm64/debugShared").toFile()

            copyOhosLibCrt(source, outputDirectory.apply { mkdirs() })

            assertEquals("CRT runtime", outputDirectory.resolve("libcrt.so").readText())
        } finally {
            temporaryDirectory.toFile().deleteRecursively()
        }
    }

    @Test
    fun `collects profile-use paths from binary options and free compiler arguments`() {
        val rootDir = File("/work/root").absoluteFile
        val absolute = File("/pgo/a.profdata").absolutePath
        assertEquals(
            emptyList<String>(),
            pgoProfileUsePaths(emptyMap(), listOf("-Xbinary=profile-generate", "-Xbinary=gc=cmc"), rootDir),
        )
        assertEquals(
            listOf(absolute, rootDir.resolve("pgo/b.profdata").path),
            pgoProfileUsePaths(
                mapOf("profile-use" to absolute),
                listOf("-Xbinary=profile-use=pgo/b.profdata", "-Xbinary=profile-use=$absolute", "-Xbinary=profile-use="),
                rootDir,
            ),
        )
    }

    @Test
    fun `profile-use paths resolve against root dir unless absolute`() {
        val rootDir = File("/work/root").absoluteFile
        val absolute = File("/pgo/default.profdata").absolutePath

        assertEquals(absolute, resolvePgoProfileUsePath(absolute, rootDir))
        assertEquals(rootDir.resolve("pgo/default.profdata").path, resolvePgoProfileUsePath("pgo/default.profdata", rootDir))
        assertEquals(rootDir.resolve("../shared/default.profdata").normalize().path, resolvePgoProfileUsePath("../shared/default.profdata", rootDir))
        assertEquals("", resolvePgoProfileUsePath("", rootDir))

        assertEquals(
            "-Xbinary=profile-use=${rootDir.resolve("pgo/default.profdata").path}",
            resolvePgoProfileUseArgument("-Xbinary=profile-use=pgo/default.profdata", rootDir),
        )
        assertEquals("-Xbinary=profile-generate", resolvePgoProfileUseArgument("-Xbinary=profile-generate", rootDir))
        assertEquals("-Xbinary=gc=cmc", resolvePgoProfileUseArgument("-Xbinary=gc=cmc", rootDir))
        assertEquals("pgo/default.profdata", resolvePgoProfileUseArgument("pgo/default.profdata", rootDir))
        assertEquals(
            mapOf("profile-use" to rootDir.resolve("a.profdata").path, "gc" to "cmc"),
            resolvePgoProfileUseBinaryOptions(mapOf("profile-use" to "a.profdata", "gc" to "cmc"), rootDir),
        )
    }

    @Test
    fun `link task resolves relative profile-use against root project and tracks it as file input`() {
        val root = buildProject()
        val app = buildProjectWithMPP(projectBuilder = { withParent(root).withName("app") }) {
            kotlin {
                ohosArm64 {
                    binaries.sharedLib {
                        binaryOption("profile-use", "pgo/binary.profdata")
                    }
                    compilerOptions.freeCompilerArgs.add("-Xbinary=profile-use=pgo/default.profdata")
                }
            }
        }.evaluate()

        val releaseLink = app.tasks.getByName("linkReleaseSharedOhosArm64") as KotlinNativeLink
        val expected = root.rootDir.resolve("pgo/default.profdata")
        val expectedBinaryOption = root.rootDir.resolve("pgo/binary.profdata")
        assertEquals(setOf(expectedBinaryOption, expected), releaseLink.pgoProfileUseInput.files)

        val arguments = releaseLink.createCompilerArguments(lenient)
        assertTrue("-Xbinary=profile-use=${expected.path}" in arguments.freeArgs, arguments.freeArgs.toString())
        assertTrue("profile-use=${expectedBinaryOption.path}" in arguments.binaryOptions.orEmpty(), arguments.binaryOptions.orEmpty().toList().toString())
    }

    @Test
    fun `apiFiles - contain api dependencies - when KotlinNativeLink task is configured before compilation's api dependencies`() {
        val parent = buildProject()
        val apiInCommon = buildProjectWithMPP(
            projectBuilder = { withParent(parent).withName("apiInCommon") }
        ) { kotlin { linuxArm64() } }.evaluate()

        val apiInLinux = buildProjectWithMPP(
            projectBuilder = { withParent(parent).withName("apiInLinux") }
        ) { kotlin { linuxArm64() } }.evaluate()

        buildProjectWithMPP(
            projectBuilder = { withParent(parent).withName("apiInIos") }
        ) { kotlin { linuxArm64() } }.evaluate()

        val exportingProject = buildProjectWithMPP(
            projectBuilder = { withParent(parent).withName("exportingProject") }
        ) {
            repositories.kotlinBuildDeps()
            repositories.mavenCentralCacheRedirector()
            kotlin {
                iosArm64()
                linuxArm64 {
                    binaries.staticLib {
                        export(project(":apiInCommon"))
                        export(project(":apiInLinux"))
                    }
                }

                sourceSets.commonMain.dependencies { api(project(":apiInCommon")) }
                sourceSets.linuxMain.dependencies { api(project(":apiInLinux")) }
                sourceSets.iosMain.dependencies { api(project(":apiInIos")) }
            }
        }

        // 1. Configure KotlinNativeLink's apiFiles before compilation's apiConfiguration is wired. Using apiFilesConfiguration directly here because apiFiles is filtered by File.exists check
        val apiFiles = (exportingProject.tasks.getByName("linkReleaseStaticLinuxArm64") as KotlinNativeLink).apiFiles

        // 2. Set up the compilations
        exportingProject.evaluate()

        assertEquals(
            hashSetOf(
                apiInCommon.layout.buildDirectory.file("classes/kotlin/linuxArm64/main/klib/apiInCommon").get().asFile,
                apiInLinux.layout.buildDirectory.file("classes/kotlin/linuxArm64/main/klib/apiInLinux").get().asFile,
            ),
            apiFiles.files,
        )
    }

    @Test
    fun `KT-72112 - eager KotlinNativeLink task instantiation - doesn't fail configuration`() {
        buildProjectWithMPP {
            // Force all tasks to instantiate eagerly
            tasks.all { }
            kotlin {
                iosSimulatorArm64().binaries.framework { }
            }
        }.evaluate()
    }

}
