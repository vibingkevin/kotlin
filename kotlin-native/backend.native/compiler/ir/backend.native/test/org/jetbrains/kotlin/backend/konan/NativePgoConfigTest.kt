/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan

import com.intellij.mock.MockProject
import com.intellij.openapi.util.Disposer
import org.jetbrains.kotlin.backend.konan.setupFromArguments
import org.jetbrains.kotlin.cli.common.arguments.K2NativeCompilerArguments
import org.jetbrains.kotlin.cli.common.messages.MessageCollector
import org.jetbrains.kotlin.cli.create
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.config.LanguageVersionSettingsImpl
import org.jetbrains.kotlin.config.incrementalCompilation
import org.jetbrains.kotlin.config.languageVersionSettings
import org.jetbrains.kotlin.config.nativeBinaryOptions.BinaryOptions
import org.jetbrains.kotlin.config.phaseConfig
import org.jetbrains.kotlin.config.phaser.PhaseConfig
import org.jetbrains.kotlin.konan.target.KonanTarget
import org.jetbrains.kotlin.konan.target.KonanTestFixtures.findKonanHome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class NativePgoConfigTest {

    // Successful PGO resolution resolves the host llvm-profdata path for the build log, which needs
    // a real toolchain; it is covered by [PgoModeTest]. These tests check the configuration wiring.

    @Test
    fun `pgo - off without profile options`() {
        val config = createConfig(produce = "program", optimization = true)
        assertEquals(PgoMode.Off, config.pgoMode)
    }

    @Test
    fun `framework produce without pgo options constructs`() {
        val config = createConfig(produce = "framework", optimization = false)
        assertEquals(PgoMode.Off, config.pgoMode)
    }

    @Test
    fun `pgo - rejects generate together with use`(@TempDir tempDir: Path) {
        val profdata = tempDir.resolve("default.profdata").toFile().apply { writeText("") }
        assertThrows(KonanCompilationException::class.java) {
            createConfig(
                    produce = "program",
                    optimization = true,
                    extraSetup = {
                        put(BinaryOptions.profileGenerate, "/data/storage/el2/base/files/pgo")
                        put(BinaryOptions.profileUse, profdata.absolutePath)
                    },
            )
        }
    }

    @Test
    fun `pgo use - rejects missing profdata`(@TempDir tempDir: Path) {
        assertThrows(KonanCompilationException::class.java) {
            createConfig(
                    produce = "program",
                    optimization = true,
                    extraSetup = { put(BinaryOptions.profileUse, tempDir.resolve("absent.profdata").toString()) },
            )
        }
    }

    @Test
    fun `pgo generate - debug build ignores pgo`() {
        val config = createConfig(
                produce = "dynamic",
                optimization = false,
                extraSetup = { put(BinaryOptions.profileGenerate, "/data/storage/el2/base/files/pgo") },
        )
        assertEquals(PgoMode.Off, config.pgoMode)
    }

    @Test
    fun `pgo generate - debug build still rejects empty value`() {
        assertThrows(KonanCompilationException::class.java) {
            createConfig(
                    produce = "dynamic",
                    optimization = false,
                    extraSetup = { put(BinaryOptions.profileGenerate, "") },
            )
        }
    }

    @Test
    fun `pgo generate - rejects non ohos arm64 target`() {
        assertThrows(KonanCompilationException::class.java) {
            createConfig(
                    target = KonanTarget.OHOS_X64.name,
                    produce = "program",
                    optimization = true,
                    extraSetup = { put(BinaryOptions.profileGenerate, "/data/storage/el2/base/files/pgo") },
            )
        }
    }

    @Test
    fun `pgo generate - rejects relative directory`() {
        assertThrows(KonanCompilationException::class.java) {
            createConfig(
                produce = "program",
                optimization = true,
                extraSetup = { put(BinaryOptions.profileGenerate, "files/pgo") },
            )
        }
    }

    @Test
    fun `pgo generate - rejects klib produce`() {
        assertThrows(KonanCompilationException::class.java) {
            createConfig(
                produce = "library",
                optimization = true,
                extraSetup = { put(BinaryOptions.profileGenerate, "/data/storage/el2/base/files/pgo") },
            )
        }
    }

    @Test
    fun `pgo - rejects enableReleaseBinaryCache`() {
        assertThrows(KonanCompilationException::class.java) {
            createConfig(
                produce = "program",
                optimization = true,
                extraSetup = {
                    put(BinaryOptions.profileGenerate, "/data/storage/el2/base/files/pgo")
                    put(BinaryOptions.enableReleaseBinaryCache, true)
                },
            )
        }
    }

    @Test
    fun `pgo generate - rejects splitBCfile`() {
        assertThrows(KonanCompilationException::class.java) {
            createConfig(
                produce = "dynamic",
                optimization = true,
                extraSetup = {
                    put(BinaryOptions.profileGenerate, "/data/storage/el2/base/files/pgo")
                    put(BinaryOptions.splitBCfile, 2u)
                },
            ).pgoMode
        }
    }

    @Test
    fun `pgo generate - rejects release incremental compilation`() {
        assertThrows(KonanCompilationException::class.java) {
            createConfig(
                produce = "dynamic",
                optimization = true,
                extraSetup = {
                    put(BinaryOptions.profileGenerate, "/data/storage/el2/base/files/pgo")
                    incrementalCompilation = true
                },
            ).pgoMode
        }
    }

    @Test
    fun `splitBCfile - can be set to 2 on ohos arm64`() {
        val config = createConfig(
            produce = "program",
            optimization = true,
            extraSetup = { put(BinaryOptions.splitBCfile, 2u) },
        )
        assertEquals(2u, config.splitBCfile)
    }

    private fun createConfig(
        target: String = KonanTarget.OHOS_ARM64.name,
        produce: String,
        optimization: Boolean,
        extraSetup: CompilerConfiguration.() -> Unit = {},
    ): NativeSecondStageCompilationConfig {
        val disposable = Disposer.newDisposable()
        try {
            val arguments = K2NativeCompilerArguments().apply {
                kotlinHome = findKonanHome()
                this.target = target
                this.produce = produce
                this.optimization = optimization
                nostdlib = true
                nodefaultlibs = true
                overrideKonanProperties = arrayOf(
                    "targetToolchain.host-$target=/tmp/ohos-pgo-test-toolchain",
                    "llvmHome.host-$target=/tmp/ohos-pgo-test-llvm",
                    "llvmHome.host=/tmp/ohos-pgo-test-llvm",
                )
            }
            val configuration = CompilerConfiguration.create(messageCollector = MessageCollector.NONE).apply {
                phaseConfig = PhaseConfig()
                languageVersionSettings = LanguageVersionSettingsImpl.DEFAULT
                setupFromArguments(arguments)
                extraSetup()
            }
            return NativeSecondStageCompilationConfig(MockProject(null, disposable), configuration)
        } catch (e: Throwable) {
            Disposer.dispose(disposable)
            throw e
        }
    }
}