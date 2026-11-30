/*
 * Copyright 2010-2020 JetBrains s.r.o. Use of this source code is governed by the Apache 2.0 license
 * that can be found in the LICENSE file.
 */
import org.jetbrains.kotlin.PlatformInfo
import org.jetbrains.kotlin.resolveEnableCompressedStackmap
import org.jetbrains.kotlin.resolveEnableCrt
import org.jetbrains.kotlin.resolveEnableHook
import org.jetbrains.kotlin.resolveEnableStackmap
import org.jetbrains.kotlin.resolveLlvmUtility
import org.jetbrains.kotlin.bitcode.CompileToBitcodeExtension
import org.jetbrains.kotlin.cacheFlavor
import org.jetbrains.kotlin.cpp.ClangFrontend
import org.jetbrains.kotlin.cpp.CompileToExecutable
import org.jetbrains.kotlin.cpp.RunGTest
import org.jetbrains.kotlin.cpp.CppUsage
import org.jetbrains.kotlin.dependencies.NativeDependenciesExtension
import org.jetbrains.kotlin.gradle.plugin.konan.tasks.KonanCacheTask
import org.jetbrains.kotlin.gradle.plugin.konan.tasks.KonanCompileTask
import org.jetbrains.kotlin.konan.target.*
import org.jetbrains.kotlin.library.KOTLIN_NATIVE_STDLIB_NAME
import org.jetbrains.kotlin.nativeDistribution.nativeDistribution
import org.jetbrains.kotlin.nativeDistribution.registerNativeBootstrapDistribution
import org.jetbrains.kotlin.platformManager
import org.gradle.kotlin.dsl.support.serviceOf
import org.gradle.process.ExecOperations
import org.jetbrains.kotlin.konan.target.Architecture as TargetArchitecture

plugins {
    id("common-configuration")
    id("test-federation-convention")
    id("com.autonomousapps.dependency-analysis")
    id("base")
    id("compile-to-bitcode")
}

val breakpad = configurations.dependencyScope("breakpad")
val breakpadClasspath = configurations.resolvable("breakpadClasspath") {
    extendsFrom(breakpad.get())
}
val googletest = configurations.dependencyScope("googletest")
val googletestClasspath = configurations.resolvable("googletestClasspath") {
    extendsFrom(googletest.get())
}
dependencies {
    breakpad("google:breakpad:2024.02.16@zip")
    // GTest 1.10.0 doesn't properly register skipped tests in an XML-report.
    // Therefore we use a fixed commit form the master branch where this problem is already fixed.
    // https://github.com/google/googletest/commit/07f4869221012b16b7f9ee685d94856e1fc9f361
    googletest("google:googletest:07f4869221012b16b7f9ee685d94856e1fc9f361@zip")
}

if (HostManager.host == KonanTarget.MACOS_ARM64) {
    project.configureJvmToolchain(JdkMajorVersion.JDK_17_0)
}

val breakpadLocationNoDependency = layout.buildDirectory.dir("breakpad")

val unpackBreakpad = tasks.register<Sync>("unpackBreakpad") {
    from(breakpadClasspath.map { zipTree(it.singleFile) })
    eachFile {
        relativePath = RelativePath(true, *relativePath.segments.drop(1).toTypedArray())
    }
    includeEmptyDirs = false
    into(breakpadLocationNoDependency)
}

val breakpadSources by configurations.creating {
    isCanBeConsumed = true
    isCanBeResolved = false
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named("sources-directory"))
        attribute(ArtifactTypeDefinition.ARTIFACT_TYPE_ATTRIBUTE, ArtifactTypeDefinition.DIRECTORY_TYPE)
    }
}

artifacts {
    add(breakpadSources.name, unpackBreakpad)
}

val googletestLocationNoDependency = layout.buildDirectory.dir("googletest")

val unpackGoogletest = tasks.register<Sync>("unpackGoogletest") {
    from(googletestClasspath.map { zipTree(it.singleFile) })
    inputs.property("ohosCapturePathPatch", 1)
    filesMatching("**/googletest/src/gtest-port.cc") {
        // OHOS device tests can use the same capture directory as Android.
        filter { line: String ->
            if (line == "#  if GTEST_OS_LINUX_ANDROID") {
                "#  if GTEST_OS_LINUX_ANDROID || defined(__OHOS__)"
            } else {
                line
            }
        }
    }
    eachFile {
        relativePath = RelativePath(true, *relativePath.segments.drop(1).toTypedArray())
    }
    includeEmptyDirs = false
    into(googletestLocationNoDependency)
}

val targetList = enabledTargets(extensions.getByType<PlatformManager>())

val nativeCoverageEnabled = providers.gradleProperty("kotlin.native.coverage")
        .map { value ->
            value.toBooleanStrictOrNull()
                    ?: error("kotlin.native.coverage must be true or false, but was '$value'")
        }
        .orElse(false)

tasks.withType<CompileToExecutable>().configureEach {
    coverageEnabled.set(nativeCoverageEnabled.zip(target) { enabled, konanTarget ->
        enabled && (konanTarget == KonanTarget.OHOS_ARM64 || konanTarget == KonanTarget.OHOS_X64)
    })
}

// The stdlib is one KLIB shared by all targets, so its precise-stack flavour
// follows the global switch rather than a per-target property.
val globalStackmapFlagForStdlib = (project.findProperty("kotlin.native.precise.stackmap") as String?)?.toBoolean() ?: true

// LockRegistry diagnostics: on by default for ohos_arm64 and ohos_x64; off for other targets.
// Override priority (highest to lowest):
//   1. -Pkotlin.native.lock.registry.<target_name>=true|false
//   2. -Pkotlin.native.lock.registry=true|false
//   3. -PenableLockRegistry (presence enables, or =true/=false)
//   4. Default: ohos_arm64 and ohos_x64
fun resolveEnableLockRegistry(target: KonanTarget): Boolean {
    fun asBool(value: Any?): Boolean? {
        if (value == null) return null
        return when (value) {
            is Boolean -> value
            is String -> value.trim().takeIf { it.isNotEmpty() }?.toBoolean()
            else -> value.toString().trim().takeIf { it.isNotEmpty() }?.toBoolean()
        }
    }
    val perTarget = asBool(project.findProperty("kotlin.native.lock.registry.${target.name}"))
    if (perTarget != null) return perTarget
    val global = asBool(project.findProperty("kotlin.native.lock.registry"))
    if (global != null) return global
    if (project.hasProperty("enableLockRegistry")) {
        return asBool(project.findProperty("enableLockRegistry")) ?: true
    }
    return target == KonanTarget.OHOS_ARM64 || target == KonanTarget.OHOS_X64
}

fun CompileToBitcodeExtension.Module.enableLockRegistry(target: KonanTarget) {
    if (resolveEnableLockRegistry(target)) {
        compilerArgs.add("-DENABLE_LOCK_REGISTRY=1")
        logger.lifecycle("[LockRegistry] ENABLE_LOCK_REGISTRY=1 for target=${target.name}")
    }
}

fun CompileToBitcodeExtension.Module.enablePreciseStackmap(target: KonanTarget) {
    if (resolveEnableStackmap(project, target)) {
        compilerArgs.add("-DENABLE_STACKMAP=1")
        // The runtime parser and LLVM emitter must agree on the stackmap format.
        compilerArgs.add(
                "-DENABLE_COMPRESSED_BITMAP_STACKMAP=" +
                        if (resolveEnableCompressedStackmap(project, target)) "1" else "0"
        )
    }
}

fun CompileToBitcodeExtension.Module.addCrtCompilerArgs(target: KonanTarget) {
    compilerArgs.add("-DENABLE_CRT=1")
    // CRT sources include headers as crt/cpp/..., while the compiler
    // working directory is this same src directory. Module headersDirs cannot
    // express that root without collapsing it to an empty relative path.
    compilerArgs.add("-I${layout.projectDirectory.dir("src").asFile.absolutePath}")
    headersDirs.from(
            layout.projectDirectory.dir("src/crt/cpp"),
            layout.projectDirectory.dir("src/alloc/crt/cpp"),
            layout.projectDirectory.dir("src/alloc/common/cpp"),
            layout.projectDirectory.dir("src/gc/crt/cpp"),
            layout.projectDirectory.dir("src/gc/common/cpp"),
            layout.projectDirectory.dir("src/gcScheduler/common/cpp"),
            layout.projectDirectory.dir("src/mm/cpp"),
            layout.projectDirectory.dir("src/externalCallsChecker/common/cpp"),
            layout.projectDirectory.dir("src/objcExport/cpp"),
            layout.projectDirectory.dir("src/main/cpp"),
            layout.projectDirectory.dir("../../third-party/common-rt"),
            layout.projectDirectory.dir("../../third-party/common-rt/common_interfaces"),
            layout.projectDirectory.dir("../../third-party/common-rt/common_components"),
            layout.projectDirectory.dir("../../third-party/common-rt/libpandabase"),
            layout.projectDirectory.dir("../../third-party/common-rt/libpandabase/utils"),
            layout.projectDirectory.dir("../../third-party/common-rt/third_party_bounds_checking_function/include"),
    )
    // common-rt ThreadHolder uses offsetof on a non-standard-layout type;
    // common-rt BUILD.gn passes the same flag. Do not patch the pinned gitlink.
    compilerArgs.add("-Wno-invalid-offsetof")
    // Opt-in NativeHook. Default OFF. Keep this runtime bitcode flag paired
    // with common-rt build.sh --hook_enable so alloc/move/free use one flavor.
    if (resolveEnableHook(project, target)) {
        compilerArgs.add("-DHOOK_ENABLE=1")
    }
}

fun crtOhosEnabled(target: KonanTarget): Boolean =
        resolveEnableCrt(project, target) && target == KonanTarget.OHOS_ARM64

fun CompileToBitcodeExtension.Module.enableCrtBitcode(target: KonanTarget) {
    enablePreciseStackmap(target)
    addCrtCompilerArgs(target)
}

fun CompileToBitcodeExtension.Module.enableCrtAwareBitcode(target: KonanTarget) {
    enablePreciseStackmap(target)
    if (crtOhosEnabled(target)) {
        addCrtCompilerArgs(target)
    }
}

// NOTE: the list of modules is duplicated in `RuntimeModule.kt`
bitcode {
    // Cannot use output of `unpackGoogletest` to support Gradle Configuration Cache working before `unpackGoogletest`
    // actually had a chance to run.
    googleTestHeadersNoDependency.from(
            googletestLocationNoDependency.map { it.dir("googletest/include") },
            googletestLocationNoDependency.map { it.dir("googlemock/include") }
    )
    googleTestHeadersDependency.set(unpackGoogletest.name)

    allTargets {
        val fixBrokenMacroExpansionInXcode15_3: List<String> = when (target) {
            KonanTarget.MACOS_ARM64, KonanTarget.MACOS_X64 -> hashMapOf(
                "TARGET_OS_OSX" to "1",
            )
            KonanTarget.IOS_ARM64 -> hashMapOf(
                "TARGET_OS_EMBEDDED" to "1",
                "TARGET_OS_IPHONE" to "1",
                "TARGET_OS_IOS" to "1",
            )
            KonanTarget.TVOS_ARM64 -> hashMapOf(
                "TARGET_OS_EMBEDDED" to "1",
                "TARGET_OS_IPHONE" to "1",
                "TARGET_OS_TV" to "1",
            )
            KonanTarget.WATCHOS_ARM64, KonanTarget.WATCHOS_ARM32, KonanTarget.WATCHOS_DEVICE_ARM64 -> hashMapOf(
                "TARGET_OS_EMBEDDED" to "1",
                "TARGET_OS_IPHONE" to "1",
                "TARGET_OS_WATCH" to "1",
            )
            else -> emptyMap()
            }.map { "-D${it.key}=${it.value}" }

        val clangArgsSpecificForKonanSources: List<String> = run {
            val konanOptions = listOfNotNull(
                    target.architecture.name.takeIf { target != KonanTarget.WATCHOS_ARM64 },
                    "ARM32".takeIf { target == KonanTarget.WATCHOS_ARM64 },
                    target.family.name.takeIf { target.family != Family.MINGW },
                    "WINDOWS".takeIf { target.family == Family.MINGW },
                    "MACOSX".takeIf { target.family == Family.OSX },
                    "APPLE".takeIf { target.family.isAppleFamily },

                    "NO_64BIT_ATOMIC".takeUnless { target.supports64BitAtomics() },
                    "NO_UNALIGNED_ACCESS".takeUnless { target.supportsUnalignedAccess() },
                    "FORBID_BUILTIN_MUL_OVERFLOW".takeUnless { target.supports64BitMulOverflow() },

                    "OBJC_INTEROP".takeIf { target.supportsObjcInterop() },
                    "HAS_FOUNDATION_FRAMEWORK".takeIf { target.hasFoundationFramework() },
                    "HAS_UIKIT_FRAMEWORK".takeIf { target.hasUIKitFramework() },
                    "REPORT_BACKTRACE_TO_IOS_CRASH_LOG".takeIf { target.supportsIosCrashLog() },
                    "SUPPORTS_GRAND_CENTRAL_DISPATCH".takeIf { target.supportsGrandCentralDispatch },
                    "SUPPORTS_SIGNPOSTS".takeIf { target.supportsSignposts },
            ).map { "KONAN_$it=1" }
            val otherOptions = listOfNotNull(
                    "USE_ELF_SYMBOLS=1".takeIf { target.binaryFormat() == BinaryFormat.ELF },
                    "ELFSIZE=${target.pointerBits()}".takeIf { target.binaryFormat() == BinaryFormat.ELF },
                    "MACHSIZE=${target.pointerBits()}".takeIf { target.binaryFormat() == BinaryFormat.MACH_O },
                    "__ANDROID__".takeIf { target.family == Family.ANDROID },
                    "USE_PE_COFF_SYMBOLS=1".takeIf { target.binaryFormat() == BinaryFormat.PE_COFF },
                    "UNICODE".takeIf { target.family == Family.MINGW },
                    "USE_WINAPI_UNWIND=1".takeIf { target.supportsWinAPIUnwind() },
                    "USE_GCC_UNWIND=1".takeIf { target.supportsGccUnwind() }
            )
            (konanOptions + otherOptions).map { "-D$it" } + fixBrokenMacroExpansionInXcode15_3
        }

        val gcFastpathEnabled = providers.gradleProperty("kotlin.native.gc_fastpath")
                .map(String::toBoolean)
                .orElse(target == KonanTarget.OHOS_ARM64)
                .get()
        val gcFastpathArgs = if (gcFastpathEnabled && target == KonanTarget.OHOS_ARM64) {
            listOf("-ffixed-x28", "-DENABLE_GC_FASTPATH=1")
        } else {
            emptyList()
        }

        defaultCompilerArgs.addAll(listOfNotNull(
                "-gdwarf-2".takeIf { kotlinBuildProperties.isNativeRuntimeDebugInfoEnabled },
                "-std=c++17",
                "-O2",
                "-fno-aligned-allocation", // TODO: Remove when all targets support aligned allocation in C++ runtime.
                "-Wall",
                "-Wextra",
                "-Wno-unused-parameter",  // False positives with polymorphic functions.
        ) + clangArgsSpecificForKonanSources)
        defaultCompilerArgs.addAll(gcFastpathArgs)

        // Reuse the pinned Secure C implementation on every runtime target, including non-CRT builds.
        val secureFormatting = module("secure_formatting") {
            srcRoot.set(layout.projectDirectory.dir(
                    "../../third-party/common-rt/third_party_bounds_checking_function"
            ))
            headersDirs.setFrom(srcRoot.dir("include"))
            compiler.set("clang")
            compilerArgs.set(listOf("-O2", "-Wall", "-Wextra", "-DSECUREC_WARP_OUTPUT=1"))
            sourceSets {
                main {
                    inputFiles.from(srcRoot.dir("src"))
                    inputFiles.setIncludes(listOf("vsnprintf_s.c", "secureprintoutput_a.c"))
                }
            }
        }
        val secureFormattingBitcode = secureFormatting.sourceSets.main.flatMap { it.task }.flatMap { it.outputFile }

        module("main") {
            enableCrtAwareBitcode(target)
            enableLockRegistry(target)
            if (target.family == Family.OHOS) {
                // musl exposes ucontext_t register fields only with GNU extensions enabled.
                compilerArgs.add("-D_GNU_SOURCE=1")
            }
            headersDirs.from(secureFormatting.srcRoot.dir("include"))
            // src/dfx carries the DFX export header used by Runtime.cpp (debug_agent/cpp/export/kotlin_debug_agent.h).
            headersDirs.from("src/dfx", "src/externalCallsChecker/common/cpp", "src/objcExport/cpp", "src/breakpad/cpp", "src/crashHandler/common/cpp", "src/utfcpp/cpp", "src/alloc/common/cpp", "src/gcScheduler/common/cpp", "src/gc/common/cpp",  "src/mm/cpp")
            sourceSets {
                main {
                    // TODO: Split out out `base` module and merge it together with `main` into `runtime.bc`
                    if (sanitizer == null) {
                        outputFile.set(layout.buildDirectory.file("bitcode/main/$target/runtime.bc"))
                    }
                    // Embed the formatter in runtime.bc so consumers need no extra library or compiler changes.
                    task.configure {
                        inputs.file(secureFormattingBitcode)
                        arguments.add(secureFormattingBitcode.map { it.asFile.absolutePath })
                    }
                }
                testFixtures {}
                test {}
            }
        }

        testsGroup("main_test") {
            testedModules.addAll("main")
            testSupportModules.addAll(
                "dfx_api",
                "noop_debugAgent",
                "mm",
                "noop_externalCallsChecker",
                "common_alloc",
                "common_gc",
                "noop_gc",
                "common_gcScheduler",
                "manual_gcScheduler",
                "objc",
                "noop_crashHandler",
            )
            if (crtOhosEnabled(target)) {
                // Match mm_test: custom_alloc includes the CRT allocator and
                // crt supplies the Kotlin/Native bridge to common-rt.
                testSupportModules.addAll("custom_alloc", "crt")
            } else {
                // TODO(KT-53776): Some tests depend on allocator being legacy.
                testSupportModules.addAll("legacy_alloc", "std_alloc")
            }
        }

        // Headers from here get reused by Swift Export, so this module should not depend on anything in the runtime
        module("objcExport") {
            enablePreciseStackmap(target)
            // There must not be any implementation files, only headers.
            sourceSets {}
        }

        module("utfcpp") {
            // Header-only library
            sourceSets {}
        }

        if (!project.hasProperty("disableBreakpad")) {
            module("breakpad") {
                enablePreciseStackmap(target)
                srcRoot.fileProvider(unpackBreakpad.map { it.destinationDir })
                val sources = listOf(
                        "client/mac/crash_generation/crash_generation_client.cc",
                        "client/mac/handler/breakpad_nlist_64.cc",
                        "client/mac/handler/dynamic_images.cc",
                        "client/mac/handler/exception_handler.cc",
                        "client/mac/handler/minidump_generator.cc",
                        "client/mac/handler/protected_memory_allocator.cc",
                        "client/minidump_file_writer.cc",
                        "common/mac/MachIPC.mm",
                        "common/mac/arch_utilities.cc",
                        "common/mac/file_id.cc",
                        "common/mac/macho_id.cc",
                        "common/mac/macho_utilities.cc",
                        "common/mac/macho_walker.cc",
                        "common/mac/string_utilities.cc",
                        "common/mac/bootstrap_compat.cc",
                        "common/convert_UTF.cc",
                        "common/md5.cc",
                        "common/string_conversion.cc",
                )
                sourceSets {
                    main {
                        inputFiles.from(srcRoot.dir("src"))
                        inputFiles.setIncludes(sources)
                        headersDirs.setFrom(project.layout.projectDirectory.dir("src/breakpad/cpp"))
                    }
                }
                // Make sure breakpad sources are downloaded when building the corresponding compilation database entry
                dependencies.add(unpackBreakpad)
                compilerArgs.set(listOf(
                        "-std=c++17",
                        "-DHAVE_MACH_O_NLIST_H",
                        "-DHAVE_CONFIG_H",
                ))

                onlyIf { it.family == Family.OSX }
            }
        } else {
            // Compiler expects breakpad.bc file. Let's give it an empty one.
            module("breakpad") {
                enablePreciseStackmap(target)
                srcRoot.set(project.layout.projectDirectory.dir("src/breakpad_stubs"))
                sourceSets {
                    main {}
                }
            }
        }

        module("libbacktrace") {
            enablePreciseStackmap(target)
            val elfSize = when (target.architecture) {
                TargetArchitecture.X64, TargetArchitecture.ARM64 -> 64
                TargetArchitecture.X86, TargetArchitecture.ARM32 -> 32
            }
            val useMachO = target.family.isAppleFamily
            val useElf = target.family in listOf(Family.LINUX, Family.ANDROID, Family.OHOS)

            sourceSets {
                main {
                    inputFiles.from(srcRoot.dir("c"))
                    inputFiles.include(listOfNotNull(
                            "atomic.c",
                            "backtrace.c",
                            "dwarf.c",
                            "elf.c".takeIf { useElf },
                            "fileline.c",
                            "macho.c".takeIf { useMachO },
                            "mmap.c",
                            "mmapio.c",
                            "posix.c",
                            "print.c",
                            "simple.c",
                            "sort.c",
                            "state.c"
                    ))
                    headersDirs.setFrom(srcRoot.dir("c/include"))
                }
            }

            compiler.set("clang")
            compilerArgs.set(listOfNotNull(
                    "-std=gnu11",
                    "-funwind-tables",
                    "-Werror",
                    "-W",
                    "-Wall",
                    "-Wwrite-strings",
                    "-Wstrict-prototypes",
                    "-Wmissing-prototypes",
                    "-Wold-style-definition",
                    "-Wmissing-format-attribute",
                    "-Wcast-qual",
                    "-O2",
                    "-DBACKTRACE_ELF_SIZE=$elfSize".takeIf { useElf },
                    "-Wno-atomic-alignment"
            ))

            onlyIf { it.supportsLibBacktrace() }
        }

        module("compiler_interface") {
            if (resolveEnableStackmap(project, target)) compilerArgs.add("-DKONAN_COMPILER_INTERFACE=1")
            enablePreciseStackmap(target)
            headersDirs.from(files("src/externalCallsChecker/common/cpp", "src/objcExport/cpp", "src/main/cpp"))
            sourceSets {
                main {}
            }
        }

        module("launcher") {
            enablePreciseStackmap(target)
            headersDirs.from(files("src/externalCallsChecker/common/cpp", "src/objcExport/cpp", "src/main/cpp"))
            sourceSets {
                main {}
            }
        }

        module("debug") {
            enablePreciseStackmap(target)
            headersDirs.from(files("src/externalCallsChecker/common/cpp", "src/objcExport/cpp", "src/main/cpp"))
            sourceSets {
                main {}
            }
        }

        module("crt") {
            enableCrtBitcode(target)
            val crtEnabled = crtOhosEnabled(target)
            onlyIf { crtEnabled }
            srcRoot.set(layout.projectDirectory.dir("src/crt"))
            headersDirs.from(files(
                    "src/alloc/common/cpp",
                    "src/gcScheduler/common/cpp",
                    "src/gc/common/cpp",
                    "src/mm/cpp",
                    "src/externalCallsChecker/common/cpp",
                    "src/objcExport/cpp",
                    "src/main/cpp",
                    "../../third-party/common-rt",
                    "../../third-party/common-rt/common_interfaces",
                    "../../third-party/common-rt/libpandabase",
                    "../../third-party/common-rt/third_party_bounds_checking_function/include"
            ))
            sourceSets {
                main {}
            }
        }

        // DFX (SR001 / SR006): in-process debug agent + runtime-side data plane.
        // dfx_api is linked always; debug_agent in Debug, noop_debugAgent in Release.
        module("dfx_api") {
            enablePreciseStackmap(target)
            srcRoot.set(layout.projectDirectory.dir("src/dfx/api"))
            headersDirs.from(files("src/main/cpp", "src/mm/cpp", "src/externalCallsChecker/common/cpp"))
            sourceSets {
                main {}
            }
        }

        // The CDP agent is POSIX-only (poll.h / arpa/inet.h); Windows targets build the
        // runtime without it and use the noop module in every configuration.
        if (target.family != Family.MINGW) {
            module("debug_agent") {
                enableCrtAwareBitcode(target)
                enableLockRegistry(target)
                srcRoot.set(layout.projectDirectory.dir("src/dfx/debug_agent"))
                headersDirs.from(files(
                    "src/dfx/api/cpp",
                    "src/dfx/debug_agent/cpp",
                    "src/externalCallsChecker/common/cpp",
                    "src/objcExport/cpp",
                    "src/main/cpp",
                    // SR007: RefChain and the upstream RetainingPath engine walk mm internals
                    // (root sets, TypeInfo, suspension, threads, GC lock, allocator traversal);
                    // the alternative was exposing mm's private headers to dfx.
                    "src/mm/cpp",
                    "src/alloc/common/cpp",
                    "src/gc/common/cpp",
                    "src/gcScheduler/common/cpp",
                ))
                sourceSets {
                    main {}
                    test {}
                }
            }

            testsGroup("debug_agent_test") {
                testedModules.addAll("debug_agent")
                testSupportModules.addAll(
                    "dfx_api",
                    "main",
                    "mm",
                    "noop_externalCallsChecker",
                    "common_alloc",
                    "legacy_alloc",
                    "std_alloc",
                    "common_gc",
                    "noop_gc",
                    "common_gcScheduler",
                    "manual_gcScheduler",
                    "objc",
                    "noop_crashHandler",
                )
            }
        }

        module("noop_debugAgent") {
            enablePreciseStackmap(target)
            srcRoot.set(layout.projectDirectory.dir("src/dfx/noop"))
            headersDirs.from(files(
                "src/dfx/debug_agent/cpp",
                "src/main/cpp",
            ))
            sourceSets {
                main {}
            }
        }

        module("common_alloc") {
            enablePreciseStackmap(target)
            srcRoot.set(layout.projectDirectory.dir("src/alloc/common"))
            headersDirs.from(files("src/gcScheduler/common/cpp", "src/gc/common/cpp", "src/mm/cpp", "src/externalCallsChecker/common/cpp", "src/objcExport/cpp", "src/main/cpp"))
            sourceSets {
                main {}
                test {}
            }
        }

        testsGroup("common_alloc_test") {
            testedModules.addAll("common_alloc")
            testSupportModules.addAll("main", "dfx_api", "noop_debugAgent", "mm", "noop_externalCallsChecker", "custom_alloc", "common_gc", "noop_gc", "common_gcScheduler", "manual_gcScheduler", "objc", "noop_crashHandler")
        }

        module("std_alloc") {
            enablePreciseStackmap(target)
            srcRoot.set(layout.projectDirectory.dir("src/alloc/std"))
            headersDirs.from(files("src/alloc/common/cpp", "src/alloc/legacy/cpp", "src/gcScheduler/common/cpp", "src/gc/common/cpp", "src/mm/cpp", "src/externalCallsChecker/common/cpp", "src/objcExport/cpp", "src/main/cpp"))
            sourceSets {
                main {}
            }
        }

        module("custom_alloc") {
            enableCrtAwareBitcode(target)
            srcRoot.set(layout.projectDirectory.dir("src/alloc/custom"))
            headersDirs.from(files("src/crt/cpp", "src/alloc/common/cpp", "src/gcScheduler/common/cpp", "src/gc/common/cpp", "src/mm/cpp", "src/externalCallsChecker/common/cpp", "src/objcExport/cpp", "src/main/cpp"))
            sourceSets {
                main {}
                test {}
                testFixtures {}
            }
        }

        testsGroup("custom_alloc_test") {
            testedModules.addAll("custom_alloc")
            // TODO(KT-53776): Some tests depend on GC not being noop.
            testSupportModules.addAll("main", "dfx_api", "noop_debugAgent", "noop_externalCallsChecker", "mm", "common_alloc", "common_gc", "concurrent_ms_gc", "common_gcScheduler", "manual_gcScheduler", "objc", "noop_crashHandler")
        }

        module("crt_alloc") {
            enableCrtBitcode(target)
            val crtEnabled = crtOhosEnabled(target)
            onlyIf { crtEnabled }
            srcRoot.set(layout.projectDirectory.dir("src/alloc/crt"))
            headersDirs.from(files(
                "src",
                "src/gc/crt/cpp",
                "src/alloc/common/cpp",
                "src/gcScheduler/common/cpp",
                "src/gc/common/cpp",
                "src/mm/cpp",
                "src/externalCallsChecker/common/cpp",
                "src/objcExport/cpp",
                "src/main/cpp",
                "../../third-party/common-rt",
                "../../third-party/common-rt/common_interfaces",
                "../../third-party/common-rt/common_components",
                "../../third-party/common-rt/libpandabase",
                "../../third-party/common-rt/libpandabase/utils",
                "../../third-party/common-rt/third_party_bounds_checking_function/include"
            ))
            sourceSets {
                main {}
                test {}
                testFixtures {}
            }
        }

        module("legacy_alloc") {
            enablePreciseStackmap(target)
            srcRoot.set(layout.projectDirectory.dir("src/alloc/legacy"))
            headersDirs.from(files("src/alloc/common/cpp", "src/gcScheduler/common/cpp", "src/gc/common/cpp", "src/mm/cpp", "src/externalCallsChecker/common/cpp", "src/objcExport/cpp", "src/main/cpp"))
            sourceSets {
                main {}
                test {}
                testFixtures {}
            }
        }

        testsGroup("std_legacy_alloc_test") {
            testedModules.addAll("legacy_alloc")
            testSupportModules.addAll("main", "dfx_api", "noop_debugAgent", "noop_externalCallsChecker", "mm", "common_alloc", "std_alloc", "common_gc", "noop_gc", "common_gcScheduler", "manual_gcScheduler", "objc", "noop_crashHandler")
        }

        module("exceptionsSupport") {
            enablePreciseStackmap(target)
            srcRoot.set(layout.projectDirectory.dir("src/exceptions_support"))
            headersDirs.from(files("src/externalCallsChecker/common/cpp", "src/objcExport/cpp", "src/main/cpp"))
            sourceSets {
                main {}
            }
        }

        module("hwasan") {
            srcRoot.set(layout.projectDirectory.dir("src/hwasan"))
            headersDirs.from(files("src/externalCallsChecker/common/cpp", "src/objcExport/cpp", "src/main/cpp"))
            sourceSets {
                main {}
            }
        }

        module("source_info_core_symbolication") {
            enablePreciseStackmap(target)
            srcRoot.set(layout.projectDirectory.dir("src/source_info/core_symbolication"))
            headersDirs.from(files("src/externalCallsChecker/common/cpp", "src/objcExport/cpp", "src/main/cpp"))
            sourceSets {
                main {}
            }

            onlyIf { it.supportsCoreSymbolication() }
        }

        module("source_info_libbacktrace") {
            enablePreciseStackmap(target)
            srcRoot.set(layout.projectDirectory.dir("src/source_info/libbacktrace"))
            headersDirs.from(files("src/externalCallsChecker/common/cpp", "src/objcExport/cpp", "src/main/cpp", "src/libbacktrace/c/include"))
            sourceSets {
                main {}
            }

            onlyIf { it.supportsLibBacktrace() }
        }

        module("objc") {
            enablePreciseStackmap(target)
            headersDirs.from(files("src/externalCallsChecker/common/cpp", "src/objcExport/cpp", "src/main/cpp"))
            sourceSets {
                main {}
            }
        }

        module("googletest") {
            srcRoot.fileProvider(unpackGoogletest.map { it.destinationDir.resolve("googletest") })
            sourceSets {
                testFixtures {
                    inputFiles.from(srcRoot.dir("src"))
                    // That's how googletest/CMakeLists.txt builds gtest library.
                    inputFiles.include("gtest-all.cc")
                    // Cannot use output of `unpackGoogletest` to support Gradle Configuration Cache working before `unpackGoogletest`
                    // actually had a chance to run.
                    headersDirs.setFrom(
                            googletestLocationNoDependency.map { it.dir("googletest") },
                            googletestLocationNoDependency.map { it.dir("googletest/include") },
                    )
                    // `inputFiles` above is a `ConfigurableFileTree`. It gets resolved into a `FileCollection` during configuration phase
                    // in order to become an input for the `ClangFrontend` task. At configuration phase the result of `unpackGoogletest` is
                    // not yet available. Therefore, `inputFiles` expands into an empty list. To make it work correctly, we have to manually
                    // override the sources for the `ClangFrontend` task  here.
                    compileTask.configure {
                        inputFiles.setFrom(srcRoot.dir("src/gtest-all.cc"))
                        inputs.file(srcRoot.file("src/gtest-port.cc"))
                    }
                }
            }
            compilerArgs.set(listOf("-std=c++17", "-O2"))
            // Make sure googletest sources are downloaded when building the corresponding compilation database entry
            dependencies.add(unpackGoogletest)
        }

        module("googlemock") {
            srcRoot.fileProvider(unpackGoogletest.map { it.destinationDir.resolve("googlemock") })
            sourceSets {
                testFixtures {
                    inputFiles.from(srcRoot.dir("src"))
                    // That's how googlemock/CMakeLists.txt builds gtest library.
                    inputFiles.include("gmock-all.cc")
                    // Cannot use output of `unpackGoogletest` to support Gradle Configuration Cache working before `unpackGoogletest`
                    // actually had a chance to run.
                    headersDirs.setFrom(
                            googletestLocationNoDependency.map { it.dir("googlemock") },
                            googletestLocationNoDependency.map { it.dir("googlemock/include") },
                            googletestLocationNoDependency.map { it.dir("googletest/include") },
                    )
                    // `inputFiles` above is a `ConfigurableFileTree`. It gets resolved into a `FileCollection` during configuration phase
                    // in order to become an input for the `ClangFrontend` task. At configuration phase the result of `unpackGoogletest` is
                    // not yet available. Therefore, `inputFiles` expands into an empty list. To make it work correctly, we have to manually
                    // override the sources for the `ClangFrontend` task  here.
                    compileTask.configure {
                        inputFiles.setFrom(srcRoot.dir("src/gmock-all.cc"))
                    }
                }
            }
            compilerArgs.set(listOf("-std=c++17", "-O2"))
            // Make sure googletest sources are downloaded when building the corresponding compilation database entry
            dependencies.add(unpackGoogletest)
        }

        module("test_support") {
            enablePreciseStackmap(target)
            headersDirs.from(files("src/externalCallsChecker/common/cpp", "src/objcExport/cpp", "src/main/cpp"))
            sourceSets {
                testFixtures {
                    inputFiles.include("**/*.cpp", "**/*.mm")
                }
            }
        }

        module("mm") {
            enableCrtAwareBitcode(target)
            headersDirs.from(files("src/alloc/common/cpp", "src/gcScheduler/common/cpp", "src/gc/common/cpp", "src/externalCallsChecker/common/cpp", "src/objcExport/cpp", "src/main/cpp"))
            if (crtOhosEnabled(target)) {
                // The OHOS CMC-only dump controls include common-rt's public
                // bridge headers directly; keep this test include seam scoped
                // to the CRT target and leave CMS/host module boundaries intact.
                headersDirs.from(files(
                        "../../third-party/common-rt",
                        "../../third-party/common-rt/common_interfaces",
                        "../../third-party/common-rt/libpandabase",
                        "../../third-party/common-rt/third_party_bounds_checking_function/include",
                ))
            }
            sourceSets {
                main {}
                test {}
            }
        }

        testsGroup("mm_test") {
            testedModules.addAll("mm")
            testSupportModules.addAll("main", "dfx_api", "noop_debugAgent", "noop_externalCallsChecker", "common_alloc", "custom_alloc", "common_gc", "noop_gc", "common_gcScheduler", "manual_gcScheduler", "objc", "noop_crashHandler")
            if (crtOhosEnabled(target)) {
                // CMC lock-order controls call the existing common-rt APIs and
                // the strong Kotlin CRT bridge. custom_alloc already embeds
                // CRTAllocator when ENABLE_CRT is set; adding the standalone
                // crt_alloc module here would duplicate Allocator::ThreadData
                // definitions. Keep the diagnostic bridge out of CMS and host
                // test binaries; link the existing OHOS libcrt.so separately.
                testSupportModules.add("crt")
            }
        }

        module("common_gc") {
            enablePreciseStackmap(target)
            srcRoot.set(layout.projectDirectory.dir("src/gc/common"))
            headersDirs.from(files("src/alloc/common/cpp", "src/gcScheduler/common/cpp", "src/mm/cpp", "src/externalCallsChecker/common/cpp", "src/objcExport/cpp", "src/main/cpp"))
            sourceSets {
                main {}
                test {}
            }
        }

        testsGroup("common_gc_test") {
            testedModules.addAll("common_gc")
            testSupportModules.addAll("main", "dfx_api", "noop_debugAgent", "mm", "noop_externalCallsChecker", "common_alloc", "custom_alloc", "noop_gc", "common_gcScheduler", "manual_gcScheduler", "objc", "noop_crashHandler")
        }

        module("cmc_gc") {
            enableCrtBitcode(target)
            val crtEnabled = crtOhosEnabled(target)
            onlyIf { crtEnabled }
            srcRoot.set(layout.projectDirectory.dir("src/gc/crt"))
            headersDirs.from(files(
                "src",
                "src/alloc/crt/cpp",
                "src/alloc/common/cpp",
                "src/gcScheduler/common/cpp",
                "src/gc/common/cpp",
                "src/mm/cpp",
                "src/externalCallsChecker/common/cpp",
                "src/objcExport/cpp",
                "src/main/cpp",
                "../../third-party/common-rt",
                "../../third-party/common-rt/common_interfaces",
                "../../third-party/common-rt/common_components",
                "../../third-party/common-rt/libpandabase",
                "../../third-party/common-rt/libpandabase/utils",
                "../../third-party/common-rt/third_party_bounds_checking_function/include"
            ))
            sourceSets {
                main {}
            }
        }

        module("noop_gc") {
            enableCrtAwareBitcode(target)
            srcRoot.set(layout.projectDirectory.dir("src/gc/noop"))
            headersDirs.from(files("src/alloc/common/cpp", "src/gcScheduler/common/cpp", "src/gc/common/cpp", "src/mm/cpp", "src/externalCallsChecker/common/cpp", "src/objcExport/cpp", "src/main/cpp"))
            sourceSets {
                main {}
            }
        }

        module("same_thread_ms_gc") {
            enableCrtAwareBitcode(target)
            srcRoot.set(layout.projectDirectory.dir("src/gc/stms"))
            headersDirs.from(files("src/alloc/common/cpp", "src/gcScheduler/common/cpp", "src/gc/common/cpp", "src/mm/cpp", "src/externalCallsChecker/common/cpp", "src/objcExport/cpp", "src/main/cpp"))
            sourceSets {
                main {}
                test {}
            }
        }

        testsGroup("stms_gc_test") {
            testedModules.addAll("same_thread_ms_gc")
            testSupportModules.addAll("main", "dfx_api", "noop_debugAgent", "mm", "noop_externalCallsChecker", "common_alloc", "common_alloc", "legacy_alloc", "std_alloc", "common_gc", "common_gcScheduler", "manual_gcScheduler", "objc", "noop_crashHandler")
        }

        testsGroup("stms_gc_custom_test") {
            testedModules.addAll("same_thread_ms_gc")
            testSupportModules.addAll("main", "dfx_api", "noop_debugAgent", "mm", "noop_externalCallsChecker", "common_alloc", "custom_alloc", "common_gc", "common_gcScheduler", "manual_gcScheduler", "objc", "noop_crashHandler")
        }

        module("pmcs_gc") {
            enableCrtAwareBitcode(target)
            srcRoot.set(layout.projectDirectory.dir("src/gc/pmcs"))
            headersDirs.from(files("src/alloc/common/cpp", "src/gcScheduler/common/cpp", "src/gc/common/cpp", "src/mm/cpp", "src/externalCallsChecker/common/cpp", "src/objcExport/cpp", "src/main/cpp"))
            sourceSets {
                main {}
                testFixtures {}
                test {}
            }
        }

        testsGroup("pmcs_gc_test") {
            testedModules.addAll("pmcs_gc")
            testSupportModules.addAll("main", "dfx_api", "noop_debugAgent", "mm", "noop_externalCallsChecker", "common_alloc", "common_alloc", "legacy_alloc", "std_alloc", "common_gc", "common_gcScheduler", "manual_gcScheduler", "objc", "noop_crashHandler")
        }

        testsGroup("pmcs_gc_custom_test") {
            testedModules.addAll("pmcs_gc")
            testSupportModules.addAll("main", "dfx_api", "noop_debugAgent", "mm", "noop_externalCallsChecker", "common_alloc", "custom_alloc", "common_gc", "common_gcScheduler", "manual_gcScheduler", "objc", "noop_crashHandler")
        }

        module("concurrent_ms_gc") {
            enableCrtAwareBitcode(target)
            srcRoot.set(layout.projectDirectory.dir("src/gc/cms"))
            headersDirs.from(files("src/alloc/common/cpp", "src/gcScheduler/common/cpp", "src/gc/common/cpp", "src/mm/cpp", "src/externalCallsChecker/common/cpp", "src/objcExport/cpp", "src/main/cpp"))
            sourceSets {
                main {}
                test {}
            }
        }

        testsGroup("cms_gc_test") {
            testedModules.addAll("concurrent_ms_gc")
            testSupportModules.addAll("main", "dfx_api", "noop_debugAgent", "mm", "noop_externalCallsChecker", "common_alloc", "common_alloc", "legacy_alloc", "std_alloc", "common_gc", "common_gcScheduler", "manual_gcScheduler", "objc", "noop_crashHandler")
        }

        testsGroup("cms_gc_custom_test") {
            testedModules.addAll("concurrent_ms_gc")
            testSupportModules.addAll("main", "dfx_api", "noop_debugAgent", "mm", "noop_externalCallsChecker", "common_alloc", "custom_alloc", "common_gc", "common_gcScheduler", "manual_gcScheduler", "objc", "noop_crashHandler")
        }

        module("common_gcScheduler") {
            enablePreciseStackmap(target)
            srcRoot.set(layout.projectDirectory.dir("src/gcScheduler/common"))
            headersDirs.from(files("src/alloc/common/cpp", "src/gc/common/cpp", "src/mm/cpp", "src/externalCallsChecker/common/cpp", "src/objcExport/cpp", "src/main/cpp"))
            sourceSets {
                main {}
                test {}
            }
        }

        testsGroup("common_gcScheduler_test") {
            testedModules.addAll("common_gcScheduler")
            testSupportModules.addAll("main", "dfx_api", "noop_debugAgent", "mm", "noop_externalCallsChecker", "common_alloc", "custom_alloc", "common_gc", "noop_gc", "manual_gcScheduler", "objc", "noop_crashHandler")
        }

        module("manual_gcScheduler") {
            enablePreciseStackmap(target)
            srcRoot.set(layout.projectDirectory.dir("src/gcScheduler/manual"))
            headersDirs.from(files("src/alloc/common/cpp", "src/gcScheduler/common/cpp", "src/gc/common/cpp", "src/mm/cpp", "src/externalCallsChecker/common/cpp", "src/objcExport/cpp", "src/main/cpp"))
            sourceSets {
                main {}
            }
        }

        module("adaptive_gcScheduler") {
            enablePreciseStackmap(target)
            srcRoot.set(layout.projectDirectory.dir("src/gcScheduler/adaptive"))
            headersDirs.from(files("src/alloc/common/cpp", "src/gcScheduler/common/cpp", "src/gc/common/cpp", "src/mm/cpp", "src/externalCallsChecker/common/cpp", "src/objcExport/cpp", "src/main/cpp"))
            sourceSets {
                main {}
                test {}
            }
        }

        testsGroup("adaptive_gcScheduler_test") {
            testedModules.addAll("adaptive_gcScheduler")
            testSupportModules.addAll("main", "dfx_api", "noop_debugAgent", "mm", "noop_externalCallsChecker", "common_alloc", "custom_alloc", "common_gc", "noop_gc", "common_gcScheduler", "objc", "noop_crashHandler")
        }

        module("aggressive_gcScheduler") {
            enablePreciseStackmap(target)
            srcRoot.set(layout.projectDirectory.dir("src/gcScheduler/aggressive"))
            headersDirs.from(files("src/alloc/common/cpp", "src/gcScheduler/common/cpp", "src/gc/common/cpp", "src/mm/cpp", "src/externalCallsChecker/common/cpp", "src/objcExport/cpp", "src/main/cpp"))
            sourceSets {
                main {}
                test {}
            }
        }

        testsGroup("aggressive_gcScheduler_test") {
            testedModules.addAll("aggressive_gcScheduler")
            testSupportModules.addAll("main", "dfx_api", "noop_debugAgent", "mm", "noop_externalCallsChecker", "common_alloc", "custom_alloc", "common_gc", "noop_gc", "common_gcScheduler", "objc", "noop_crashHandler")
        }

        module("impl_externalCallsChecker") {
            enablePreciseStackmap(target)
            srcRoot.set(layout.projectDirectory.dir("src/externalCallsChecker/impl"))
            headersDirs.from("src/alloc/common/cpp", "src/gcScheduler/common/cpp", "src/gc/common/cpp", "src/mm/cpp", "src/externalCallsChecker/common/cpp", "src/objcExport/cpp", "src/main/cpp")
            sourceSets {
                main {}
            }
        }

        module("noop_externalCallsChecker") {
            enablePreciseStackmap(target)
            srcRoot.set(layout.projectDirectory.dir("src/externalCallsChecker/noop"))
            headersDirs.from("src/externalCallsChecker/common/cpp", "src/objcExport/cpp", "src/main/cpp")
            sourceSets {
                main {}
            }
        }

        if (!project.hasProperty("disableBreakpad")) {
            module("impl_crashHandler") {
                enablePreciseStackmap(target)
                srcRoot.set(layout.projectDirectory.dir("src/crashHandler/impl"))
                // Cannot use output of `unpackBreakpad` to support Gradle Configuration Cache working before `unpackBreakpad`
                // actually had a chance to run.
                headersDirs.from("src/main/cpp", "src/breakpad/cpp", breakpadLocationNoDependency.get().dir("src"))
                sourceSets {
                    main {
                        // This task depends on breakpad headers being present.
                        compileTask.configure {
                            dependsOn(unpackBreakpad)
                        }
                    }
                }
                onlyIf { it.family == Family.OSX }
            }
        } else {
            module("impl_crashHandler") {
                enablePreciseStackmap(target)
                srcRoot.set(layout.projectDirectory.dir("src/crashHandler/noop"))
                sourceSets {
                    main {}
                }
            }
        }

        module("noop_crashHandler") {
            enablePreciseStackmap(target)
            srcRoot.set(layout.projectDirectory.dir("src/crashHandler/noop"))
            sourceSets {
                main {}
            }
        }

        module("xctest_launcher") {
            enablePreciseStackmap(target)
            headersDirs.from(files("src/externalCallsChecker/common/cpp", "src/objcExport/cpp", "src/main/cpp"))

            sourceSets {
                main {}
            }
            onlyIf { it.family.isAppleFamily }
        }
    }
}

val compileStubFiles by tasks.registering {
    description = "Compile precise-stack AArch64 assembly stubs"
    group = "kotlin-native"

    val canBuildMacosStubs = HostManager.host == KonanTarget.MACOS_ARM64
    val ohosStubDir = layout.projectDirectory.dir("src/main/cpp/aarch64_linux_ohos_stubs").asFile
    val ohosSources = fileTree(ohosStubDir) { include("*.s") }.files.toList()
    val ohosOutputDir = layout.buildDirectory.dir("bitcode/main/ohos_arm64/aarch64_linux_ohos_stubs_objs").get().asFile
    val ohosOutputs = ohosSources.map { ohosOutputDir.resolve(it.name.replace(Regex("\\.s$"), ".o")) }

    val macosStubDir = layout.projectDirectory.dir("src/main/cpp/aarch64_macos_stubs").asFile
    val macosSources = if (canBuildMacosStubs) fileTree(macosStubDir) { include("*.s") }.files.toList() else emptyList()
    val macosOutputDir = if (canBuildMacosStubs) {
        layout.buildDirectory.dir("bitcode/main/macos_arm64/aarch64_macos_stubs_objs").get().asFile
    } else null
    val macosOutputs = macosOutputDir?.let { dir ->
        macosSources.map { dir.resolve(it.name.replace(Regex("\\.s$"), ".o")) }
    }.orEmpty()

    inputs.files(ohosSources + macosSources)
    outputs.files(ohosOutputs + macosOutputs)

    val platformManager = project.extensions.getByType<PlatformManager>()
    val nativeDependencies = project.extensions.getByType<NativeDependenciesExtension>()
    val execOperations = serviceOf<ExecOperations>()

    dependsOn(nativeDependencies.targetDependency(KonanTarget.OHOS_ARM64))
    dependsOn(nativeDependencies.llvmDependency)

    doLast {
        ohosOutputDir.mkdirs()
        ohosSources.forEach { source ->
            val output = ohosOutputDir.resolve(source.name.replace(Regex("\\.s$"), ".o"))
            execOperations.exec {
                commandLine(
                    platformManager.resolveLlvmUtility("clang", KonanTarget.OHOS_ARM64),
                    "-c", source.absolutePath,
                    "-o", output.absolutePath,
                    "-target", "aarch64-linux-ohos",
                )
            }
        }

        macosOutputDir?.let { outputDir ->
            outputDir.mkdirs()
            macosSources.forEach { source ->
                val output = outputDir.resolve(source.name.replace(Regex("\\.s$"), ".o"))
                execOperations.exec {
                    commandLine(
                        platformManager.resolveLlvmUtility("clang"),
                        "-c", source.absolutePath,
                        "-o", output.absolutePath,
                        "-target", "arm64-apple-macos",
                        "-arch", "arm64",
                    )
                }
            }
        }
    }
}

val nativeProjectDir = project(":kotlin-native").layout.projectDirectory

tasks.withType<CompileToExecutable>().configureEach {
    if (name.matches(Regex("ohos_.*MainTest(_ASAN|_HWASAN|_TSAN)?Compile"))) {
        linkerArgs.addAll("--wrap=OH_GetSdkApiVersion", "--wrap=dlsym")
    }
}

if (resolveEnableCrt(project, KonanTarget.OHOS_ARM64)) {
    val crtTest = Regex("ohos_arm64(Mm|Main)Test(_ASAN|_HWASAN|_TSAN)?")
    val libCrtFile = nativeProjectDir.file("dist/konan/targets/ohos_arm64/native/libcrt.so")

    tasks.withType<CompileToExecutable>().configureEach {
        if (name.endsWith("Compile") && name.removeSuffix("Compile").matches(crtTest)) {
            dependsOn(compileStubFiles)
            // CRT-aware mm/main tests call into common-rt via the strong CRT bridge.
            // Link the matching CPF LLVM 19 libcrt.so; copy it beside the kexe on device.
            linkerArgs.add(libCrtFile.asFile.absolutePath)
            // Runtime gtests are not final binaries, so Linker.kt does not add the
            // precise-stack entry stubs automatically. Keep the test lane's C-to-
            // Kotlin and unwind anchors paired with the OHOS StackMap runtime.
            val ohosStubObjs = layout.buildDirectory.dir("bitcode/main/ohos_arm64/aarch64_linux_ohos_stubs_objs")
            linkerArgs.addAll(ohosStubObjs.map { dir ->
                dir.asFileTree.matching {
                    include("EnterKotlinFromCppStub.o")
                    include("N2KStub.o")
                    include("KonanStartStub.o")
                }.files.map { it.absolutePath }.sorted()
            })
        }
    }

    tasks.withType<RunGTest>().configureEach {
        if (name.matches(crtTest)) libCrt.set(libCrtFile)
    }
}

val copyOhosStubObjsToDist by tasks.registering(Sync::class) {
    description = "Copy OHOS precise-stack stub objects to the Kotlin/Native distribution"
    group = "kotlin-native"
    dependsOn(compileStubFiles)
    from(layout.buildDirectory.dir("bitcode/main/ohos_arm64/aarch64_linux_ohos_stubs_objs")) {
        include("*.o")
    }
    into(nativeProjectDir.dir("dist/konan/targets/ohos_arm64/stubs_objs"))
}

val copyMacosStubObjsToDist = if (HostManager.host == KonanTarget.MACOS_ARM64) {
    tasks.register<Sync>("copyMacosStubObjsToDist") {
        description = "Copy macOS precise-stack stub objects to the Kotlin/Native distribution"
        group = "kotlin-native"
        dependsOn(compileStubFiles)
        from(layout.buildDirectory.dir("bitcode/main/macos_arm64/aarch64_macos_stubs_objs")) {
            include("*.o")
        }
        into(nativeProjectDir.dir("dist/konan/targets/macos_arm64/stubs_objs"))
    }
} else null

val copyStubObjsToDist by tasks.registering {
    description = "Copy precise-stack stub objects to the Kotlin/Native distribution"
    group = "kotlin-native"
    dependsOn(copyOhosStubObjsToDist)
    copyMacosStubObjsToDist?.let { dependsOn(it) }
}

// Dist konanc already links aarch64_macos_stubs/*.o. Host runtime gtests go
// through CompileToExecutable and never see those objects, so symbols such as
// EnterKotlinFromCppStub stay undefined. Pass the same .o files to the mm gtest
// link only; dumpMemoryAsync / race oracle / runtime-switch stay parked.
if (HostManager.host == KonanTarget.MACOS_ARM64) {
    tasks.named<CompileToExecutable>("macos_arm64MmTestCompile") {
        dependsOn(compileStubFiles)
        val macosStubObjs = layout.buildDirectory.dir("bitcode/main/macos_arm64/aarch64_macos_stubs_objs")
        // K2RStub.o / K2NStub.o carry a GOT of Kotlin_* runtime entrypoints
        // that exist only in konanc-linked binaries. Host C++ gtests only need
        // the C-to-Kotlin entry stub plus N2K/KonanStart unwind PC anchors.
        linkerArgs.addAll(macosStubObjs.map { dir ->
            dir.asFileTree.matching {
                include("EnterKotlinFromCppStub.o")
                include("N2KStub.o")
                include("KonanStartStub.o")
            }.files.map { it.absolutePath }.sorted()
        })
    }
}

val objcExportApi by configurations.creating {
    isCanBeConsumed = true
    isCanBeResolved = false
    attributes {
        attribute(CppUsage.USAGE_ATTRIBUTE, objects.named(CppUsage.API))
        attribute(ArtifactTypeDefinition.ARTIFACT_TYPE_ATTRIBUTE, ArtifactTypeDefinition.DIRECTORY_TYPE)
    }
}

artifacts {
    // This should be a "public headers" directory and this configuration with artifacts should be defined by
    // CompileToBitcodePlugin itself.
    add(objcExportApi.name, layout.projectDirectory.dir("src/objcExport/cpp"))
}

val runtimeBitcode by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
    attributes {
        attribute(CppUsage.USAGE_ATTRIBUTE, objects.named(CppUsage.LLVM_BITCODE))
    }
}

dependencies {
    runtimeBitcode(project(":kotlin-native:runtime"))
}

targetList.forEach { target ->
    // TODO: replace with a more convenient user-facing task that can build for a specific target.
    //       like compileToBitcode with optional argument --target.
    tasks.register("${target}Runtime") {
        description = "Build all main runtime modules for $target"
        group = CompileToBitcodeExtension.BUILD_TASK_GROUP
        val dependencies = runtimeBitcode.incoming.artifactView {
            attributes {
                attribute(TargetWithSanitizer.TARGET_ATTRIBUTE, target.withSanitizer())
            }
        }.files
        dependsOn(dependencies)
    }
}

val hostRuntime by tasks.registering {
    description = "Build all main runtime modules for host"
    group = CompileToBitcodeExtension.BUILD_TASK_GROUP
    dependsOn("${PlatformInfo.hostName}Runtime")
}

val hostRuntimeTests by tasks.registering {
    description = "Runs all runtime tests for host"
    group = CompileToBitcodeExtension.VERIFICATION_TASK_GROUP
    dependsOn("${PlatformInfo.hostName}RuntimeTests")
}

tasks.named("assemble") {
    dependsOn(targetList.map { "${it}Runtime" })
}

val hostAssemble by tasks.registering {
    dependsOn("${PlatformInfo.hostName}Runtime")
}

tasks.named("clean", Delete::class) {
    this.delete(layout.buildDirectory)

    // Make sure `clean` always run, when requested.
    this.outputs.upToDateWhen { false }
}

// region: Stdlib

val nativeBootstrapDistribution = registerNativeBootstrapDistribution()
val useCurrentCompilerForStdlib = providers.gradleProperty("kotlin.native.stdlib.useCurrentCompiler")
        .map(String::toBoolean)
        .orElse(false)

val stdlibBuildTask by tasks.registering(KonanCompileTask::class) {
    group = BasePlugin.BUILD_GROUP
    description = "Build the Kotlin/Native standard library"

    if (useCurrentCompilerForStdlib.get()) {
        this.compilerDistributionRoot.set(nativeDistribution.map { it.root })
        dependsOn(":kotlin-native:distCompiler")
    } else {
        this.compilerDistributionRoot.set(nativeBootstrapDistribution.map { it.root })
    }

    this.outputDirectory.set(
            layout.buildDirectory.dir("stdlib/${HostManager.hostName}/stdlib")
    )

    this.extraOpts.addAll(listOfNotNull(
            "-no-default-libs",
            "-nostdlib",
            "-Werror".takeIf { !kotlinBuildProperties.disableWerror },
            "-Xallow-kotlin-package",
            "-Xexplicit-api=strict",
            "-Xexpect-actual-classes",
            "-Xklib-ir-inliner=intra-module",
            "-Xcontext-parameters",
            "-Xname-based-destructuring=complete",
            "-module-name", KOTLIN_NATIVE_STDLIB_NAME,
            "-opt-in=kotlin.RequiresOptIn",
            "-opt-in=kotlin.contracts.ExperimentalContracts",
            "-opt-in=kotlin.ExperimentalMultiplatform",
            "-opt-in=kotlin.native.internal.InternalForKotlinNative",
            "-Xdont-warn-on-error-suppression",
            "-Xstdlib-compilation",
            "-Xklib-relative-path-base=${rootDir.canonicalPath}",

            // See addReturnValueCheckerInfo() in libraries/stdlib/build.gradle.kts:
            "-Xreturn-value-checker=full",

            "-Xfragment-refines=nativeMain:nativeWasm,nativeMain:nativeWasmWasi,nativeMain:common,nativeWasmWasi:nativeWasm,nativeWasm:common,nativeWasm:commonNonJvm,commonNonJvm:common",
            "-Xmanifest-native-targets=${platformManager.targetValues.joinToString(separator = ",") { it.visibleName }}",
            if (!globalStackmapFlagForStdlib) "-Xbinary=enableStackmap=false" else null,

            // Between making a language feature stable and the next bootstrap, we need to keep providing the compiler argument.
            // But this produces a warning
            // "The argument ... is redundant for the current language version ..."
            // in the bootstrap test and fails because of -Werror.
            // To work around it, we suppress the warning.
            "-Xwarning-level=REDUNDANT_CLI_ARG:disabled",
    ))

    val common by sourceSets.creating {
        srcDir(project(":kotlin-stdlib").file("common/src/kotlin"))
        srcDir(project(":kotlin-stdlib").file("common/src/generated"))
        srcDir(project(":kotlin-stdlib").file("unsigned/src"))
        srcDir(project(":kotlin-stdlib").files("src").builtBy(":prepare:build.version:writeStdlibVersion"))
        srcDir(project(":kotlin-test").files("annotations-common/src/main/kotlin"))
        srcDir(project(":kotlin-test").files("common/src/main/kotlin"))
    }

    val commonNonJvm by sourceSets.creating {
        srcDir(project(":kotlin-stdlib").file("common-non-jvm/src"))
    }

    val nativeWasm by sourceSets.creating {
        srcDir(project(":kotlin-stdlib").file("native-wasm/src/"))
    }

    val nativeWasmWasi by sourceSets.creating {
        srcDir(project(":kotlin-stdlib").file("native-wasm/wasi/"))
    }

    val nativeMain by sourceSets.creating {
        srcDir(project(":kotlin-native:Interop:Runtime").file("src/main/kotlin"))
        srcDir(project(":kotlin-native:Interop:Runtime").file("src/native/kotlin"))
        srcDir(project.file("src/main/kotlin"))
    }
}

val nativeStdlib by tasks.registering(Sync::class) {
    from(stdlibBuildTask)
    into(project.layout.buildDirectory.dir("nativeStdlib"))
}

val cacheableTargetNames = platformManager.hostPlatform.cacheableTargets

cacheableTargetNames.forEach { targetName ->
    val optVariants = if (platformManager.targetByName(targetName).family == Family.OHOS) {
        listOf(false)
    } else {
        listOf(false, true)
    }
    for (withOptimizations in optVariants) {
        val optSuffix = if (withOptimizations) "Opt" else ""
        tasks.register("${targetName}StdlibCache${optSuffix}", KonanCacheTask::class.java) {
            val dist = nativeDistribution

            // Requires Native distribution with stdlib klib and runtime modules for `targetName`.
            this.compilerDistributionRoot.set(dist.map { it.root })
            dependsOn(":kotlin-native:distCompiler")
            dependsOn(":kotlin-native:${targetName}CrossDistRuntime")
            inputs.dir(dist.map { it.runtime(targetName) }) // manually depend on runtime modules (stdlib cache links these modules in)

            this.klib.fileProvider(nativeStdlib.map { it.destinationDir })
            this.target.set(targetName)
            this.withOptimizations.set(withOptimizations)
            this.makePerFileCache.set(!withOptimizations)
            // This path is used in `:kotlin-native:${targetName}StdlibCache`
            val cacheFlavor = cacheFlavor(targetName, withOptimizations)
            this.cacheDirectory.set(layout.buildDirectory.dir("cache/$targetName/$cacheFlavor"))
            this.cacheName.set(KOTLIN_NATIVE_STDLIB_NAME)
        }
    }
}

// endregion

// Apply after module-specific compiler flags: several C runtime modules replace
// defaultCompilerArgs, so adding coverage only to those defaults misses them.
tasks.withType<ClangFrontend>().configureEach {
    arguments.addAll(nativeCoverageEnabled.zip(targetName) { enabled, name ->
        if (enabled && name in setOf("ohos_arm64", "ohos_x64")) {
            listOf("-fprofile-instr-generate", "-fcoverage-mapping")
        } else emptyList()
    })
}
