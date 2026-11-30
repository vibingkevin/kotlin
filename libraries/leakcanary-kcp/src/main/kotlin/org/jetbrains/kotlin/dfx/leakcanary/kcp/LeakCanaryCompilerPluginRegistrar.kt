/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 */

package org.jetbrains.kotlin.dfx.leakcanary.kcp

import org.jetbrains.kotlin.dfx.leakcanary.kcp.bridge.RememberBridge
import org.jetbrains.kotlin.dfx.leakcanary.kcp.fir.RememberFirRegistrar
import org.jetbrains.kotlin.dfx.leakcanary.kcp.ir.RememberIrGen
import org.jetbrains.kotlin.backend.common.extensions.IrGenerationExtension
import org.jetbrains.kotlin.compiler.plugin.CompilerPluginRegistrar
import org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.fir.extensions.FirExtensionRegistrarAdapter

@OptIn(ExperimentalCompilerApi::class)
class LeakCanaryCompilerPluginRegistrar : CompilerPluginRegistrar() {
    override val supportsK2: Boolean get() = true

    override fun ExtensionStorage.registerExtensions(configuration: CompilerConfiguration) {
        RememberBridge.reset()
        FirExtensionRegistrarAdapter.registerExtension(RememberFirRegistrar())
        IrGenerationExtension.registerExtension(RememberIrGen())
    }
}
