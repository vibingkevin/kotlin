package org.jetbrains.kotlin.backend.konan

import org.jetbrains.kotlin.backend.konan.driver.NativeBackendPhaseContext
import org.jetbrains.kotlin.backend.konan.util.toObsoleteKind
import org.jetbrains.kotlin.config.CommonConfigurationKeys
import org.jetbrains.kotlin.config.nativeBinaryOptions.AndroidProgramType
import org.jetbrains.kotlin.config.nativeBinaryOptions.BinaryOptions
import org.jetbrains.kotlin.config.nativeBinaryOptions.GC
import org.jetbrains.kotlin.config.nativeBinaryOptions.MemoryManagerMode
import org.jetbrains.kotlin.konan.KonanExternalToolFailure
import org.jetbrains.kotlin.konan.TempFiles
import org.jetbrains.kotlin.konan.config.NativeConfigurationKeys
import org.jetbrains.kotlin.konan.exec.Command
import org.jetbrains.kotlin.konan.file.File
import org.jetbrains.kotlin.konan.library.components.nativeIncludedBinaries
import org.jetbrains.kotlin.konan.library.linkerOpts
import org.jetbrains.kotlin.konan.target.CompilerOutputKind
import org.jetbrains.kotlin.konan.target.Family
import org.jetbrains.kotlin.konan.target.HostManager
import org.jetbrains.kotlin.konan.target.KonanTarget
import org.jetbrains.kotlin.konan.target.LinkerArguments
import org.jetbrains.kotlin.konan.target.OhosConfigurables
import org.jetbrains.kotlin.konan.target.LinkerOutputKind
import org.jetbrains.kotlin.library.metadata.isCInteropLibrary
import org.jetbrains.kotlin.library.uniqueName
import kotlin.io.path.name
import kotlin.io.path.pathString

internal fun determineLinkerOutput(context: NativeBackendPhaseContext): LinkerOutputKind =
        when (context.config.produce) {
            CompilerOutputKind.FRAMEWORK -> {
                val staticFramework = context.config.produceStaticFramework
                if (staticFramework) LinkerOutputKind.STATIC_LIBRARY else LinkerOutputKind.DYNAMIC_LIBRARY
            }
            CompilerOutputKind.TEST_BUNDLE,
            CompilerOutputKind.DYNAMIC_CACHE,
            CompilerOutputKind.DYNAMIC -> LinkerOutputKind.DYNAMIC_LIBRARY
            CompilerOutputKind.STATIC_CACHE,
            CompilerOutputKind.STATIC -> LinkerOutputKind.STATIC_LIBRARY
            CompilerOutputKind.PROGRAM -> run {
                if (context.config.target.family == Family.ANDROID) {
                    val configuration = context.config.configuration
                    val androidProgramType = configuration.get(BinaryOptions.androidProgramType) ?: AndroidProgramType.Default
                    when (androidProgramType) {
                        AndroidProgramType.Standalone -> LinkerOutputKind.EXECUTABLE
                        AndroidProgramType.NativeActivity -> LinkerOutputKind.DYNAMIC_LIBRARY
                    }
                }
                LinkerOutputKind.EXECUTABLE
            }
            else -> TODO("${context.config.produce} should not reach native linker stage")
        }

// TODO: We have a Linker.kt file in the shared module.
internal class Linker(
    private val config: NativeSecondStageCompilationConfig,
    private val linkerOutput: LinkerOutputKind,
    private val outputFiles: OutputFiles,
    private val tempFiles: TempFiles,
    private val isCoverageEnabled: Boolean = false,
) {
    private val platform = config.platform
    private val linker = platform.linker
    private val target = config.target
    private val optimize = config.optimizationsEnabled
    private val debug = config.debug || config.lightDebug

    fun linkCommands(
            outputFile: String,
            objectFiles: List<ObjectFile>,
            dependenciesTrackingResult: DependenciesTrackingResult,
            caches: ResolvedCacheBinaries,
    ): List<Command> {
        val nativeDependencies = dependenciesTrackingResult.nativeDependenciesToLink

        val includedBinariesLibraries = config.libraryToCache?.let { listOf(it.klib) }
                ?: nativeDependencies.filterNot { config.cachedLibraries.isLibraryCached(it) }
        val includedBinaries = includedBinariesLibraries.flatMap { library ->
            library.nativeIncludedBinaries(config.target)?.nativeIncludedBinaryFilePaths?.map { it.pathString }.orEmpty()
        }

        val libraryProvidedLinkerFlags = dependenciesTrackingResult.allNativeDependencies.map { it.linkerOpts }.flatten()
        return runLinker(outputFile, objectFiles, includedBinaries, libraryProvidedLinkerFlags, caches)
    }

    private fun buildModuleIncludesLinkerFlags(): List<String> {
        val moduleIncludeOnly = config.moduleIncludeOnly
        val moduleIncludes = config.moduleIncludes
        val runtimeName = config.runtimeName
        val stdlibName = config.stdlibName
        val outputModule = config.outputModule
        if (moduleIncludeOnly.isEmpty()) return emptyList()

        val stubsDir = tempFiles.create("module_stub_libs")
        stubsDir.mkdirs()

        val stubModules = moduleIncludes.keys.toMutableSet()
        stubModules += runtimeName
        stubModules += stdlibName

        val emptyCSource = File(stubsDir, "empty.c").also { it.writeBytes(ByteArray(0)) }
        for (moduleName in stubModules) {
            val stubSo = File(stubsDir, "lib${moduleName}.so")
            if (!stubSo.exists) {
                val compilerCmd = config.clang.clangCXX(
                        "-shared", "-nostdlib",
                        "-o", stubSo.absolutePath,
                        emptyCSource.absolutePath
                )
                Command(compilerCmd).getResult(withErrors = false, handleError = false)
            }
        }

        val flags = mutableListOf("-L${stubsDir.absolutePath}")
        for (moduleName in moduleIncludes.keys.filter { it != outputModule}) {
            flags += "-l${moduleName}"
        }
        flags += "-l${runtimeName}"
        flags += "-l${stdlibName}"
        return flags
    }

    private fun asLinkerArgs(args: List<String>): List<String> {
        if (linker.useCompilerDriverAsLinker) {
            return args
        }

        val result = mutableListOf<String>()
        for (arg in args) {
            // If user passes compiler arguments to us - transform them to linker ones.
            if (arg.startsWith("-Wl,")) {
                result.addAll(arg.substring(4).split(','))
            } else {
                result.add(arg)
            }
        }
        return result
    }

    private fun stubObjectsForTarget(): List<ObjectFile> {
        if (target != KonanTarget.OHOS_ARM64 && target != KonanTarget.MACOS_ARM64) return emptyList()
        if (!config.enableStackmap) return emptyList()
        // `moduleIncludeOnly.isNotEmpty()` ≡ "modular/split build AND this binary is not the runtime carrier".
        if (config.moduleIncludeOnly.isNotEmpty()) return emptyList()
        // Kotlin 2.4 represents separately linked cache artifacts explicitly. Keep the
        // trampoline providers in the final runtime carrier instead of every cache.
        if (!config.isFinalBinary) return emptyList()

        val stubsDir = "${config.distribution.konanHome}/konan/targets/${target.name}/stubs_objs"
        return listOf(
                "N2KStub.o",
                "K2NStub.o",
                "K2RStub.o",
                "KonanStartStub.o",
                "EnterKotlinFromCppStub.o",
        ).map { "$stubsDir/$it" }
    }

    private fun ohosProfileRuntimeLinkage(): ProfileRuntimeLinkage =
            profileRuntimeLinkage(config.pgoMode, linkerOutput) {
                val configurables = platform.configurables as OhosConfigurables
                val llvmVersion = checkNotNull(configurables.llvmVersion) { "llvmVersion is not configured for $target" }
                ohosProfileRuntimeArchivePath(configurables.absoluteTargetToolchain, llvmVersion)
            }

    private fun runLinker(
            outputFile: String,
            objectFiles: List<ObjectFile>,
            includedBinaries: List<String>,
            libraryProvidedLinkerFlags: List<String>,
            caches: ResolvedCacheBinaries,
    ): List<Command> {
        val additionalLinkerArgs: List<String>
        val executable: String

        when (config.produce) {
            CompilerOutputKind.TEST_BUNDLE -> {
                val bundleDir = File(outputFile)
                val name = bundleDir.name.removeSuffix(config.produce.suffix())
                require(target.family.isAppleFamily)
                val bundleRelativePath = if (target.family == Family.OSX) "Contents/MacOS/$name" else name
                additionalLinkerArgs = listOf("-bundle", "-dead_strip")
                val bundlePath = bundleDir.child(bundleRelativePath)
                bundlePath.parentFile.mkdirs()
                executable = bundlePath.absolutePath
            }
            CompilerOutputKind.FRAMEWORK -> {
                val framework = File(outputFile)
                val dylibName = framework.name.removeSuffix(".framework")
                val dylibRelativePath = when (target.family) {
                    Family.IOS,
                    Family.TVOS,
                    Family.WATCHOS -> dylibName
                    Family.OSX -> "Versions/A/$dylibName"
                    else -> error(target)
                }
                additionalLinkerArgs = listOf("-dead_strip", "-install_name", "@rpath/${framework.name}/$dylibRelativePath")
                val dylibPath = framework.child(dylibRelativePath)
                dylibPath.parentFile.mkdirs()
                executable = dylibPath.absolutePath
            }
            else -> {
                additionalLinkerArgs = if (target.family.isAppleFamily) {
                    when (config.produce) {
                        CompilerOutputKind.DYNAMIC_CACHE ->
                            listOf("-install_name", outputFiles.dynamicCacheInstallName)
                        else -> listOf("-dead_strip")
                    }
                } else {
                    emptyList()
                }
                executable = outputFiles.nativeBinaryFile
            }
        }
        File(executable).delete()

        val moduleIncludesFlags = buildModuleIncludesLinkerFlags()

        val stubObjects = stubObjectsForTarget()
        val libcrtFile = if (
            config.gc == GC.CONCURRENT_MARK_AND_COPY ||
            config.allocationMode == AllocationMode.CRT ||
            config.memoryManagerMode == MemoryManagerMode.RUNTIME_SWITCH
        ) {
            File(config.distribution.defaultNatives(target)).child("libcrt.so").also { file ->
                check(file.exists) {
                    "libcrt.so not found at ${file.absolutePath}. " +
                            "gc=cmc / allocator=crt / runtimeSwitchMemoryManager=true requires a CRT-enabled distribution."
                }
            }
        } else {
            null
        }
        val cmcDynamicLibraries = libcrtFile?.let { listOf(it.absolutePath) } ?: emptyList()
        // Add an rpath to the dist native dir so an in-place run resolves it. (ELF/ohos
        // doesn't need this: libcrt.so is found via the app's native-lib search path.)
        val appleLibcrtRpath = if (libcrtFile != null && target.family.isAppleFamily) {
            listOf("-rpath", libcrtFile.parentFile.absolutePath)
        } else {
            emptyList()
        }
        val profileRuntime = ohosProfileRuntimeLinkage()
        var linkerArgs = asLinkerArgs(config.configuration.getNotNull(NativeConfigurationKeys.LINKER_ARGS)) +
                caches.dynamic +
                libraryProvidedLinkerFlags + additionalLinkerArgs + moduleIncludesFlags + appleLibcrtRpath +
                (if (config.enableThinLTO) config.thinLtoLinkerOptions() else emptyList()) +
                profileRuntime.linkerArgs

        return with(linker) {
            LinkerArguments(
                    tempFiles = tempFiles,
                    objectFiles = objectFiles + stubObjects,
                    executable = executable,
                    staticLibraries = linker.linkStaticLibraries(includedBinaries) + caches.static + profileRuntime.staticLibraries,
                    dynamicLibraries = caches.dynamic + cmcDynamicLibraries,
                    linkerArgs = linkerArgs,
                    optimize = optimize,
                    debug = debug,
                    kind = linkerOutput,
                    outputDsymBundle = outputFiles.symbolicInfoFile,
                    sanitizer = config.sanitizer?.toObsoleteKind(),
                    needsProfileLibrary = isCoverageEnabled,
            ).finalLinkCommands().map { command ->
                val distributor = config.thinLtoDistributor
                if (config.enableThinLTO && HostManager.hostIsMingw) {
                    Command(listOf(config.windowsThinLtoLinkerPath) + command.args, command.redirectInputFile, command.workingDirectory)
                } else if (distributor != null &&
                        java.io.File(command.argsWithExecutable.first()).name == "ld.lld") {
                    DistributedThinLtoLink(
                            command.argsWithExecutable, command.redirectInputFile, command.workingDirectory,
                            DistributedThinLtoSettings(
                                    llvmHome = java.io.File(platform.absoluteLlvmHome),
                                    plugin = java.io.File(config.thinLtoPluginPath),
                                    worker = java.io.File(config.thinLtoWorkerPath),
                                    jobs = config.thinLtoJobs,
                                    distributor = distributor,
                                    target = target,
                            ))
                } else command
            }
        }
    }
}

internal fun runLinkerCommands(context: NativeBackendPhaseContext, commands: List<Command>, cachingInvolved: Boolean) = try {
    commands.forEach {
        it.logWith(context::log)
        it.execute()
    }
} catch (e: KonanExternalToolFailure) {
    val extraUserInfo = if (cachingInvolved) {
        val incrementalCompilationEnabled = context.config.configuration[CommonConfigurationKeys.INCREMENTAL_COMPILATION] == true
        val workaround = when {
            incrementalCompilationEnabled ->
                "incremental compilation (kotlin.incremental.native=false)"
            else ->
                "compiler caches (https://kotl.in/disable-native-cache)"
        }
        """
            Please try to disable $workaround and rerun the build.

            Also, consider filing an issue with full Gradle log here: https://kotl.in/issue
            """.trimIndent()
    } else null

    val extraUserSetupInfo = run {
        context.config.resolvedLibraries.getFullList()
                .filter { it.isCInteropLibrary() }
                .mapNotNull { library ->
                    library.manifestProperties["userSetupHint"]?.let {
                        "From ${library.uniqueName}:\n$it".takeIf { it.isNotEmpty() }
                    }
                }
                .mapIndexed { index, message -> "$index. $message" }
                .takeIf { it.isNotEmpty() }
                ?.joinToString(separator = "\n\n")
                ?.let {
                    "It seems your project produced link errors.\nProposed solutions:\n\n$it\n"
                }
    }

    val extraInfo = listOfNotNull(extraUserInfo, extraUserSetupInfo).joinToString(separator = "\n")

    context.reportCompilationError("${e.toolName} invocation reported errors\n$extraInfo\n${e.message}")
}
