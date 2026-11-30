/*
 * Copyright 2010-2025 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.config.nativeBinaryOptions

import org.jetbrains.kotlin.config.CompilerConfigurationKey
import kotlin.properties.PropertyDelegateProvider
import kotlin.properties.ReadOnlyProperty

// Note: options defined in this class are a part of user interface, including the names:
// users can pass these options using a -Xbinary=name=value compiler argument or corresponding Gradle DSL.
object BinaryOptions : BinaryOptionRegistry() {
    val runtimeAssertionsMode by option<RuntimeAssertsMode>()

    val checkStateAtExternalCalls by booleanOption()

    val printModule by booleanOption()

    val splitBCfile by uintOption()

    val llvmSplitPath by stringOption()

    // Opt-in for OHOS optimized final binaries: use LLVM ThinLTO instead of compiler Full LTO.
    val enableThinLTO by booleanOption()
    val thinLtoJobs by uintOption()
    // Optional local lld backend cache directory; unset or blank disables caching.
    val thinLTOCacheDir by stringOption()
    // Optional executable accepting a JSON batch of ThinLTO backend tasks on stdin.
    val thinLtoDistributor by stringOption()

    // Enable cross-klib reference analysis to reduce exported symbols in split compilation mode.
    val codesizeOpt by booleanOption()

    val moduleIncludeOnly by listStringOption()

    val forceExportInternalSymbolNames by listStringOption()

    val emitRuntimeOpt by option<RuntimeEmissionMode>()

    val emitRuntime by booleanOption()

    val emitStdlib by booleanOption()

    val moduleIncludes by dictStringOption()

    val runtimeName by stringOption()

    val stdlibName by stringOption()

    val outputModule by stringOption()

    val printToOhosHiLog by booleanOption()

    val memoryModel by option<MemoryModel>()

    val freezing by option<Freezing>()

    val stripDebugInfoFromNativeLibs by booleanOption()

    val sourceInfoType by option<SourceInfoType>()
    val coreSymbolicationImageListType by option<CoreSymbolicationImageListType>()

    val androidProgramType by option<AndroidProgramType>()

    val unitSuspendFunctionObjCExport by option<UnitSuspendFunctionObjCExport>()

    val objcExportSuspendFunctionLaunchThreadRestriction by option<ObjCExportSuspendFunctionLaunchThreadRestriction>()

    val objcExportDisableSwiftMemberNameMangling by booleanOption()

    val objcExportIgnoreInterfaceMethodCollisions by booleanOption()

    val objcExportReportNameCollisions by booleanOption()

    val objcExportErrorOnNameCollisions by booleanOption()

    val objcExportEntryPointsPath by stringOption()
    val objcExportExpandEntryPoints by booleanOption()

    val cExportEntryPointsPath by stringOption()

    val objcExportExplicitMethodFamily by booleanOption()

    val objcExportBlockExplicitParameterNames by booleanOption()

    val dumpObjcSelectorToSignatureMapping by stringOption()

    val gc by option<GC>(shortcut = { it.shortcut })

    /**
     * Enable the precise-stackmap code generation and runtime contract.
     * The target-specific default is resolved by the Native backend.
     */
    val enableStackmap by booleanOption()

    val verifyKotlinStack by booleanOption()

    /** Keep x28 reserved for the OHOS CRT TLS / GC-phase fast path. */
    val enableGcFastpath by booleanOption()

    val gcSchedulerType by option<GCSchedulerType>(hideValue = { it.deprecatedWithReplacement != null })

    val gcMarkSingleThreaded by booleanOption()

    val fixedBlockPageSize by uintOption()

    val concurrentWeakSweep by booleanOption()

    val concurrentMarkMaxIterations by uintOption()

    val gcMutatorsCooperate by booleanOption()

    val auxGCThreads by uintOption()

    val linkRuntime by option<RuntimeLinkageStrategy>()

    val bundleId by stringOption()
    val bundleShortVersionString by stringOption()
    val bundleVersion by stringOption()

    val appStateTracking by option<AppStateTracking>()

    val sanitizer by option<SanitizerKind>()

    val compileBitcodeWithXcodeLlvm by booleanOption()

    val objcDisposeOnMain by booleanOption()

    val objcDisposeWithRunLoop by booleanOption()

    val disableMmap by booleanOption()

    val mmapTag by uintOption()

    val enableSafepointSignposts by booleanOption()

    val forceNativeThreadStateForFunctions by listOption(StringValueParser)

    val packFields by booleanOption()

    val cInterfaceMode by option<CInterfaceGenerationMode>()

    val globalDataLazyInit by booleanOption()

    val swiftExport by booleanOption()

    val genericSafeCasts by booleanOption()

    val smallBinary by booleanOption()

    /**
     * Controls LLVM optimization level for bitcode optimization pipelines (module / LTO).
     * Currently only [LlvmBinaryOptimizationLevel.Os] is supported.
     */
    val llvmOptimizationLevel by option<LlvmBinaryOptimizationLevel>(invalidValueIsError = true)

    val preCodegenInlineThreshold by uintOption()

    val enableDebugTransparentStepping by booleanOption()

    val debugCompilationDir by stringOption()

    val pagedAllocator by booleanOption()

    /**
     * Enable LockRegistry deadlock diagnostics at runtime init.
     * Requires a runtime built with ENABLE_LOCK_REGISTRY (ohos_arm64 / ohos_x64 default).
     * Hosts pass `-Xbinary=lockRegistry=true` the same way as `-Xbinary=gc=cmc`.
     */
    val lockRegistry by booleanOption()

    val latin1Strings by booleanOption()

    val stackProtector by option<StackProtectorMode>()

    val minidumpLocation by stringOption()

    val minidumpOnSIGTERM by booleanOption()

    val cCallMode by option<CCallMode>()

    /**
     * Generate a macOS Catalyst binary for the given architecture
     */
    val macabi by booleanOption()

    val escapeAnalysisPropagateExiledToHeapObjects by booleanOption()

    val perFileCacheForStdlib by booleanOption()

    /**
     * When `true`, llvm postprocessing will be done in Kotlin compiler;
     * when `false`, new custom llvm C++ passes will be used.
     * This option exists as a workaround, if new passes introduce regressions.
     */
    val runLLVMPassesInCompiler by booleanOption()

    val enableReleaseBinaryCache by booleanOption()

    /**
     * IR-PGO instrumentation: `-Xbinary=profile-generate=<dir>`, or bare `-Xbinary=profile-generate` for
     * [PROFILE_GENERATE_DEFAULT_DIR]. An empty value (`profile-generate=`) is rejected.
     * LLVM `PGOOptions` sets the on-module profile path pattern. Mutually exclusive with [profileUse].
     */
    val profileGenerate by stringOption(PROFILE_GENERATE)

    const val PROFILE_GENERATE: String = "profile-generate"

    // App sandbox path, mapped to /data/app/el2/<userId>/base/<bundle>/files/pgo (hdc-pullable).
    const val PROFILE_GENERATE_DEFAULT_DIR: String = "/data/storage/el2/base/files/pgo"

    const val PROFILE_GENERATE_EMPTY_VALUE_ERROR: String =
            "Empty value for binary option '$PROFILE_GENERATE': specify an on-device directory " +
                    "(-Xbinary=$PROFILE_GENERATE=<dir>) or remove '=' (-Xbinary=$PROFILE_GENERATE) " +
                    "to use the default directory $PROFILE_GENERATE_DEFAULT_DIR"

    /**
     * IR-PGO feedback compilation: `-Xbinary=profile-use=/path/to/default.profdata`.
     * A relative path is resolved against the compiler working directory; the Kotlin Gradle plugin
     * resolves it against the Gradle root project directory before invoking the compiler.
     * Mutually exclusive with [profileGenerate].
     */
    val profileUse by stringOption("profile-use")
}

open class BinaryOption<T : Any>(
        val name: String,
        val valueParser: ValueParser<T>,
        val compilerConfigurationKey: CompilerConfigurationKey<T> = CompilerConfigurationKey.create(name),
        val invalidValueIsError: Boolean = false,
) {
    interface ValueParser<T : Any> {
        fun parse(value: String): T?
        val validValuesHint: String?
    }
}

open class BinaryOptionRegistry {
    private val registeredOptionsByName = mutableMapOf<String, BinaryOption<*>>()

    protected fun register(option: BinaryOption<*>) {
        val previousOption = registeredOptionsByName[option.name]
        if (previousOption != null) {
            error("option '${option.name}' is registered twice")
        }
        registeredOptionsByName[option.name] = option
    }

    fun getByName(name: String): BinaryOption<*>? = registeredOptionsByName[name]

    protected fun booleanOption(): PropertyDelegateProvider<Any?, ReadOnlyProperty<Any?, CompilerConfigurationKey<Boolean>>> =
            PropertyDelegateProvider { _, property ->
                val option = BinaryOption(property.name, BooleanValueParser)
                register(option)
                ReadOnlyProperty { _, _ ->
                    option.compilerConfigurationKey
                }
            }

    protected fun uintOption(): PropertyDelegateProvider<Any?, ReadOnlyProperty<Any?, CompilerConfigurationKey<UInt>>> =
            PropertyDelegateProvider { _, property ->
                val option = BinaryOption(property.name, UIntValueParser)
                register(option)
                ReadOnlyProperty { _, _ ->
                    option.compilerConfigurationKey
                }
            }

    /** [name] overrides the CLI name derived from the property (e.g. for hyphenated names). */
    protected fun stringOption(
            name: String? = null,
    ): PropertyDelegateProvider<Any?, ReadOnlyProperty<Any?, CompilerConfigurationKey<String>>> =
            PropertyDelegateProvider { _, property ->
                val option = BinaryOption(name ?: property.name, StringValueParser)
                register(option)
                ReadOnlyProperty { _, _ ->
                    option.compilerConfigurationKey
                }
            }

    protected fun <T : Any> listOption(
            elementValueParser: BinaryOption.ValueParser<T>
    ): PropertyDelegateProvider<Any?, ReadOnlyProperty<Any?, CompilerConfigurationKey<List<T>>>> = PropertyDelegateProvider { _, property ->
        val option = BinaryOption(property.name, ListValueParser(elementValueParser))
        register(option)
        ReadOnlyProperty { _, _ ->
            option.compilerConfigurationKey
        }
    }

    protected inline fun <reified T : Enum<T>> option(
            noinline shortcut: (T) -> String? = { null },
            noinline hideValue: (T) -> Boolean = { false },
            invalidValueIsError: Boolean = false,
    ): PropertyDelegateProvider<Any?, ReadOnlyProperty<Any?, CompilerConfigurationKey<T>>> =
            PropertyDelegateProvider { _, property ->
                val option = BinaryOption(
                        property.name,
                        EnumValueParser(enumValues<T>().toList(), shortcut, hideValue),
                        invalidValueIsError = invalidValueIsError,
                )
                register(option)
                ReadOnlyProperty { _, _ ->
                    option.compilerConfigurationKey
                }
            }

    protected fun listStringOption(): PropertyDelegateProvider<Any?, ReadOnlyProperty<Any?, CompilerConfigurationKey<List<String>>>> =
            PropertyDelegateProvider { _, property ->
                val option = BinaryOption(property.name, object : BinaryOption.ValueParser<List<String>> {
                override fun parse(value: String): List<String> {
                    val content = value.trim().removePrefix("[").removeSuffix("]").trim()
                    if (content.isEmpty()) return emptyList()
                    return content.split(";", " ").map { it.trim() }.filter { it.isNotEmpty() }
                }
                override val validValuesHint: String?
                    get() = "semicolon-separated list, optionally wrapped in brackets: [a;b;c] or a;b;c"
                })
                register(option)
                ReadOnlyProperty { _, _ ->
                    option.compilerConfigurationKey
                }
            }
            
    protected fun dictStringOption(): PropertyDelegateProvider<Any?, ReadOnlyProperty<Any?, CompilerConfigurationKey<Map<String, List<String>>>>> =
            PropertyDelegateProvider { _, property ->
                val option = BinaryOption(property.name, object : BinaryOption.ValueParser<Map<String, List<String>>> {
                override fun parse(value: String): Map<String, List<String>> {
                    val content = value.trim().removePrefix("{").removeSuffix("}").trim()
                    if (content.isEmpty()) return emptyMap()
                    val entries = mutableListOf<String>()
                    var depth = 0
                    var start = 0
                    for (index in content.indices) {
                        when (content[index]) {
                            '[' -> depth++
                            ']' -> if (depth > 0) depth--
                            ';' -> if (depth == 0) {
                                entries += content.substring(start, index).trim()
                                start = index + 1
                            }
                        }
                    }
                    entries += content.substring(start).trim()

                    val result = linkedMapOf<String, List<String>>()
                    for (entry in entries) {
                        if (entry.isEmpty()) continue
                        val colonIndex = entry.indexOf(':')
                        if (colonIndex <= 0) return emptyMap()

                        val key = entry.substring(0, colonIndex).trim()
                        if (key.isEmpty()) return emptyMap()

                        val rawValue = entry.substring(colonIndex + 1).trim()
                        if (!rawValue.startsWith("[") || !rawValue.endsWith("]")) return emptyMap()

                        val valueStr = rawValue.removePrefix("[").removeSuffix("]").trim()
                        val values = if (valueStr.isEmpty()) {
                            emptyList()
                        } else {
                            valueStr.split(";").map { it.trim() }.filter { it.isNotEmpty() }
                        }
                        result[key] = values
                    }

                    return result
                }
                override val validValuesHint: String?
                    get() = "dictionary format: {A:[a;b;c];B:[d;e]}"
                })
                register(option)
                ReadOnlyProperty { _, _ ->
                    option.compilerConfigurationKey
                }
            }
}

private object BooleanValueParser : BinaryOption.ValueParser<Boolean> {
    override fun parse(value: String): Boolean? = value.toBooleanStrictOrNull()

    override val validValuesHint: String?
        get() = "true|false"
}

private object UIntValueParser : BinaryOption.ValueParser<UInt> {
    override fun parse(value: String): UInt? = value.toUIntOrNull()

    override val validValuesHint: String?
        get() = "non-negative-number"
}

private object StringValueParser : BinaryOption.ValueParser<String> {
    override fun parse(value: String) = value
    override val validValuesHint: String?
        get() = "string"
}

private class ListValueParser<T : Any>(
        val elementValueParser: BinaryOption.ValueParser<T>
) : BinaryOption.ValueParser<List<T>> {
    override fun parse(value: String): List<T>? {
        if (value == "") return emptyList()

        return value.split(";").map {
            elementValueParser.parse(it) ?: return null
        }
    }

    override val validValuesHint: String?
        get() = "semicolon-separated list of ${elementValueParser.validValuesHint}"

}

@PublishedApi
internal class EnumValueParser<T : Enum<T>>(
    val values: List<T>,
    val shortcut: (T) -> String?,
    val hideValue: (T) -> Boolean,
) : BinaryOption.ValueParser<T> {
    override fun parse(value: String): T? = values.firstOrNull {
        // TODO: should we really ignore case here?
        it.name.equals(value, ignoreCase = true) || (shortcut(it)?.equals(value, ignoreCase = true) ?: false)
    }

    override val validValuesHint: String?
        get() = values.filter { !hideValue(it) }.map {
            val fullName = "$it".lowercase()
            shortcut(it)?.let { short ->
                "$fullName (or: $short)"
            } ?: fullName
        }.joinToString("|")
}
