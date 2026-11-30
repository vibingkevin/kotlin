/*
 * Copyright 2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.backend.konan

import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionException
import java.util.concurrent.Executors
import kotlinx.cinterop.*
import llvm.*
import org.jetbrains.kotlin.backend.common.phaser.createSimpleNamedCompilerPhase
import org.jetbrains.kotlin.backend.konan.driver.NativeBackendPhaseContext
import org.jetbrains.kotlin.backend.konan.llvm.LlvmPassesProfile
import org.jetbrains.kotlin.backend.konan.llvm.addLlvmPassesProfile
import org.jetbrains.kotlin.backend.konan.llvm.print
import kotlin.system.measureTimeMillis
import org.jetbrains.kotlin.cli.CliDiagnostics
import org.jetbrains.kotlin.cli.report
import org.jetbrains.kotlin.config.nativeBinaryOptions.BinaryOptions
import org.jetbrains.kotlin.config.nativeBinaryOptions.MemoryManagerMode
import org.jetbrains.kotlin.config.nativeBinaryOptions.RuntimeEmissionMode
import org.jetbrains.kotlin.konan.target.ClangFlags
import org.jetbrains.kotlin.konan.target.HostManager
import org.jetbrains.kotlin.util.PhaseType
import org.jetbrains.kotlin.util.tryMeasureDynamicPhaseTime

internal data class ThinLtoPreLinkInput(
        val module: LLVMModuleRef,
        val bitcodeFile: File,
        val takeModule: () -> LLVMModuleRef,
        val releaseContext: () -> Unit,
        val stripTemporaryUsedEntries: (LLVMModuleRef) -> Unit = {},
)

internal val ThinLtoPreLinkPhase = createSimpleNamedCompilerPhase<NativeBackendPhaseContext, ThinLtoPreLinkInput, List<File>>(
        name = "ThinLtoPreLink",
        outputIfNotEnabled = { _, _, _, _ -> error("ThinLtoPreLink must be enabled for ThinLTO") },
) { context, input ->
    val config = context.config
    val unusableTools = buildList {
        if (!File(config.thinLtoPluginPath).isFile) add(config.thinLtoPluginPath)
        if (HostManager.hostIsMingw && !File(config.windowsThinLtoLinkerPath).canExecute()) add(config.windowsThinLtoLinkerPath)
    }
    if (unusableTools.isNotEmpty()) {
        context.reportCompilationError("Missing or unusable ThinLTO tools: ${unusableTools.joinToString()}. " +
                "Run :kotlin-native:distTools.")
    }
    val prefix = input.bitcodeFile.absolutePath + ".thin."
    val output = (0 until config.thinLtoPartitions).map { File("$prefix$it.bc") }
    try {
        context.runThinLtoPreLink(input, output)
    } catch (e: ThinLtoPreLinkException) {
        context.reportCompilationError("ThinLTO pre-link failed: ${e.message}")
    }
    output
}

internal fun NativeSecondStageCompilationConfig.safepointExpansionMode(): SafepointExpansionMode = when {
    !enableStackmap -> SAFEPOINT_EXPANSION_NONE
    memoryManagerMode == MemoryManagerMode.CRT -> if (enableGcFastpath) SAFEPOINT_EXPANSION_CRT_FASTPATH else SAFEPOINT_EXPANSION_CRT_NO_FASTPATH
    memoryManagerMode == MemoryManagerMode.NATIVE -> SAFEPOINT_EXPANSION_NATIVE
    else -> SAFEPOINT_EXPANSION_NONE
}

private fun NativeBackendPhaseContext.runThinLtoPreLink(input: ThinLtoPreLinkInput, output: List<File>) = memScoped {
    val module = input.module
    val triple = LLVMGetTarget(module)!!.toKString()
    val timePasses = config.phaseConfig.needProfiling
    val manager = performanceManager
    val collectProfile = manager != null || timePasses
    val pipelineConfig = createLTOFinalPipelineConfig(this@runThinLtoPreLink, triple, closedWorld = false, timePasses = timePasses)
            .copyConfiguringSaveIr(this@runThinLtoPreLink, "ThinLtoPreLink")
    fun pipeline(name: String, steps: List<String>, dumpSubdirectory: String) =
            object : LlvmOptimizationPipeline(
                    pipelineConfig.copy(saveIrDirectory = pipelineConfig.saveIrDirectory?.resolve(dumpSubdirectory)),
                    null, this@runThinLtoPreLink,
            ) {
                override val pipelineName = name
                override val passes = steps
            }

    fun reportProfile(profile: LlvmPassesProfile?) {
        if (profile != null) {
            manager?.addLlvmPassesProfile(profile)
            if (timePasses) profile.print()
        }
    }

    val expansion = config.safepointExpansionMode()
    val optimization = config.thinLtoOptimizationFlag
    val inline = if (config.inlineForPerformance) 1 else 0
    val stackmap = if (config.enableStackmap) 1 else 0
    val preserveExports = config.emitRuntimeOpt == RuntimeEmissionMode.RUNTIME
    val contexts = allocArray<LLVMContextRefVar>(output.size)
    val partitions = allocArray<LLVMModuleRefVar>(output.size)
    for (index in output.indices) {
        contexts[index] = LLVMContextCreate()
        partitions[index] = null
    }
    try {
        val serialPipeline = buildList {
            if (preserveExports) add("thinlto-pre-link<$optimization>")
            add(if (preserveExports) "kotlin-thinlto-internalize<preserve-exports>" else "kotlin-thinlto-internalize")
            addAll(listOf("ipsccp", "globalopt", "globaldce"))
            if (expansion == SAFEPOINT_EXPANSION_NATIVE) {
                if (inline != 0) add("kotlin-thinlto-safepoint-alias")
                add("kotlin-thinlto-prepare-reads")
            }
        }
        if (!preserveExports) insertAliasToEntryPoint(this@runThinLtoPreLink, module)
        val singlePartition = alloc<IntVar>()
        val preparationMillis = measureTimeMillis {
            pipeline("llvm-thinlto-module-preparation", serialPipeline, "module").use {
                reportProfile(it.executeWithProfile(module, collectProfile))
            }
            manager.tryMeasureDynamicPhaseTime("llvm-thinlto-split", PhaseType.Backend) {
                checkThinLtoError(LLVMKotlinSplitModuleForThinLto(
                        input.takeModule(), output.size, if (preserveExports) 1 else 0, contexts, partitions, singlePartition.ptr,
                ))
            }
            input.releaseContext()
        }
        if (timePasses) println("ThinLTO serial preparation and splitting: ${preparationMillis} ms")
        if (output.size > 1 && singlePartition.value != 0) {
            config.configuration.report(CliDiagnostics.KONAN_ARGUMENT_STRONG_WARNING,
                    "ThinLTO blockaddress references require a single nonempty partition")
        }

        val partitionPipeline = listOf("thinlto-pre-link<$optimization>", "name-anon-globals",
                "kotlin-thinlto-postlink-flags<$expansion;$inline$stackmap>", "verify")
        val workers = Executors.newFixedThreadPool(
                minOf(output.size, config.thinLtoJobs, Runtime.getRuntime().availableProcessors()),
        )
        val jobs = ArrayList<CompletableFuture<LlvmPassesProfile?>>(output.size)
        try {
            for ([index, file] in output.withIndex()) {
                val partition = partitions[index]!!
                jobs += CompletableFuture.supplyAsync({
                    pipeline("llvm-thinlto-pre-link", partitionPipeline, "partition-$index").use {
                        val profile = it.executeWithProfile(partition, collectProfile)
                        input.stripTemporaryUsedEntries(partition)
                        checkThinLtoError(LLVMKotlinWriteThinLtoBitcode(partition, it.targetMachine, file.absolutePath))
                        profile
                    }
                }, workers)
            }
            CompletableFuture.allOf(*jobs.toTypedArray()).join()
            for (job in jobs) {
                reportProfile(job.join())
            }
        } catch (e: CompletionException) {
            throw e.cause ?: e
        } finally {
            workers.shutdown()
            // Even if submission failed, jobs already using the LLVM contexts must finish.
            CompletableFuture.allOf(*jobs.toTypedArray()).handle { _, _ -> Unit }.join()
        }
    } finally {
        for (index in output.indices) {
            partitions[index]?.let { LLVMDisposeModule(it) }
            LLVMContextDispose(contexts[index])
        }
    }
}

private class ThinLtoPreLinkException(message: String) : RuntimeException(message)

private fun checkThinLtoError(error: LLVMErrorRef?) {
    if (error == null) return
    val message = LLVMGetErrorMessage(error)!!
    try {
        throw ThinLtoPreLinkException(message.toKString())
    } finally {
        LLVMDisposeErrorMessage(message)
    }
}

/** Keep target machine options from the existing clang invocation. lld owns all ThinLTO backends. */
internal fun NativeSecondStageCompilationConfig.thinLtoLinkerOptions(): List<String> = buildList {
    if (HostManager.hostIsMingw) add("--rsp-quoting=windows")
    add("--load-pass-plugin=$thinLtoPluginPath")
    add("--thinlto-jobs=$thinLtoJobs")
    configuration.get(BinaryOptions.thinLTOCacheDir)?.takeIf { it.isNotBlank() }?.let {
        add("--thinlto-cache-dir=$it")
    }
    add("--lto-O3")
    add("--lto-CGO3")
    // lld has no size-level switch. Select the size-aware ThinLTO backend pipeline explicitly, as Full LTO does.
    if (thinLtoOptimizationFlag != "O3") add("--lto-newpm-passes=thinlto<$thinLtoOptimizationFlag>")
    // Prefer loop alignment after partitioning changes code layout.
    add("--mllvm=-align-loops=64")
    val target = platform.configurables
    target.targetCpu?.let { add("--plugin-opt=mcpu=$it") }
    target.targetCpuFeatures?.takeIf { it.isNotEmpty() }?.let { add("--mllvm=-mattr=$it") }
    target.llvmInlineThreshold?.let { add("--mllvm=-inline-threshold=$it") }
    val flags = (target as ClangFlags).clangFlags
    for (index in flags.indices) {
        if (flags[index] == "-mllvm") {
            val value = flags.getOrNull(index + 1) ?: error("Missing -mllvm value")
            val stackmapOnly = value.startsWith("-enable-compressed-bitmap-stackmap=") ||
                    value.startsWith("-enable-kotlin-stub-generator=") ||
                    value.startsWith("-enable-machine-outliner=") ||
                    value.startsWith("-aarch64-mark-kotlin-function=")
            if (enableStackmap || !stackmapOnly) add("--mllvm=$value")
        }
    }
}
