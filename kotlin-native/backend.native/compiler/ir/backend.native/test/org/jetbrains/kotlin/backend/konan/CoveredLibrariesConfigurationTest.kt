/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */
package org.jetbrains.kotlin.backend.konan

import com.intellij.mock.MockProject
import com.intellij.openapi.util.Disposer
import org.jetbrains.kotlin.cli.common.arguments.K2NativeCompilerArguments
import org.jetbrains.kotlin.cli.common.diagnosticsCollector
import org.jetbrains.kotlin.cli.common.messages.MessageCollector
import org.jetbrains.kotlin.cli.create
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.config.LanguageVersionSettingsImpl
import org.jetbrains.kotlin.config.languageVersionSettings
import org.jetbrains.kotlin.config.phaseConfig
import org.jetbrains.kotlin.config.phaser.PhaseConfig
import org.jetbrains.kotlin.diagnostics.KtDiagnosticWithoutSource
import org.jetbrains.kotlin.konan.target.KonanTestFixtures.findKonanHome
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.test.*

class CoveredLibrariesConfigurationTest {
    @Test
    fun `repeated access resolves coverage libraries and reports an unlinked library only once`() {
        val home = File(findKonanHome())
        val library = home.resolve("dist/klib/common/stdlib")
        assertTrue(library.resolve("default/manifest").isFile, "Requires the local Native test distribution")
        val disposable = Disposer.newDisposable()
        try {
            val arguments = K2NativeCompilerArguments().apply {
                kotlinHome = home.absolutePath
                target = "ohos_arm64"
                produce = "dynamic"
                nostdlib = true
                nodefaultlibs = true
                coveredLibraries = arrayOf(library.absolutePath)
            }
            val configuration = CompilerConfiguration.create(messageCollector = MessageCollector.NONE).apply {
                phaseConfig = PhaseConfig()
                languageVersionSettings = LanguageVersionSettingsImpl.DEFAULT
                setupFromArguments(arguments)
            }
            val config = NativeSecondStageCompilationConfig(MockProject(null, disposable), configuration)
            val selected = config.coveredLibraries
            assertTrue(selected.isEmpty())
            repeat(5) { assertSame(selected, config.coveredLibraries) }
            val messages = configuration.diagnosticsCollector.diagnostics
                    .filterIsInstance<KtDiagnosticWithoutSource>().map { it.message }
            assertEquals(1, messages.count { it.contains("not included in the current link") }, messages.toString())
        } finally {
            Disposer.dispose(disposable)
        }
    }
}
