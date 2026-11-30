import org.jetbrains.kotlin.PlatformInfo
import org.jetbrains.kotlin.konan.HostLibcxxRuntimeLibraries
import org.jetbrains.kotlin.konan.target.Family
import org.jetbrains.kotlin.konan.target.HostManager
import org.jetbrains.kotlin.tools.lib
import org.jetbrains.kotlin.tools.ToolExecutionTask
import java.io.File

plugins {
    id("common-configuration")
    id("test-federation-convention")
    id("com.autonomousapps.dependency-analysis")
    id("native-interop-plugin")
    id("project-tests-convention")
    id("test-inputs-check-v2")
}

dependencies {
    implementation(kotlinStdlib()) // `kotlinStdlib()` is not available in kotlin-native/build-tools project
    cppImplementation(project(":kotlin-native:llvmDebugInfoC"))
    cppLink(project(path = ":kotlin-native:llvmDebugInfoC", configuration = "cppLinkElementsOhos"))
    cppImplementation(project(":kotlin-native:libllvmext"))
    cppLink(project(path = ":kotlin-native:libllvmext", configuration = "cppLinkElementsOhos"))
    testRuntimeOnly(libs.junit.jupiter.engine)
    testRuntimeOnly(libs.junit.platform.launcher)
}

// Resolve cpf LLVM from kotlin.native.llvm.ohos.* without referencing KonanTarget.OHOS_*
// (build-tools may compile against bootstrap utils that lack those enum entries).
val ohosLlvmProperty = "kotlin.native.llvm.ohos.${HostManager.host.name}.dev"
val ohosLlvmAddress = property(ohosLlvmProperty) as? String
    ?: error("Missing $ohosLlvmProperty — required to link libllvmstubs-ohos against cpf-llvm")
val cpfLlvmHome = "${nativeDependencies.nativeDependenciesRoot}/${ohosLlvmAddress.substringAfterLast("/")}"
// Keep in sync with HostLibcxxRuntimeLibraries.LLVM_SHARED_SONAME. Do not read that constant
// here: this script is compiled against bootstrap kotlin-native-utils, which may lag the tree.
val llvmSharedSoname = "libLLVM.so.19.1"

// Kotlin/JNI bindings come only from :llvmInterop. This project links the same C stubs against
// cpf-19 (+ shims) so kniBridge ordinals match; generateBindings is off on purpose.
val communityInterop = project(":kotlin-native:llvmInterop")
val communityGenInteropStubs = communityInterop.tasks.named("genInteropStubs")

nativeInteropPlugin {
    defFileName.set("llvm.def")
    defFile.set(communityInterop.layout.projectDirectory.file("llvm.def"))
    nativeLibraryBaseName.set("llvmstubs-ohos")
    generateBindings.set(false)
    cStubsDirectory.set(communityInterop.layout.buildDirectory.dir("nativeInteropStubs/c"))
    commonCompilerArgs.set(buildList {
        addAll(listOf("-Wall", "-W", "-Wno-unused-parameter", "-Wwrite-strings", "-Wmissing-field-initializers"))
        addAll(listOf("-pedantic", "-Wno-long-long", "-Wcovered-switch-default", "-Wdelete-non-virtual-dtor"))
        addAll(listOf("-DNDEBUG", "-D__STDC_CONSTANT_MACROS", "-D__STDC_FORMAT_MACROS", "-D__STDC_LIMIT_MACROS"))
    })
    cCompilerArgs.set(buildList {
        add("-std=c99")
        if (PlatformInfo.isWindows()) {
            add("-target")
            add("x86_64-pc-windows-gnu")
            add("-isystem")
            add("${nativeDependencies.hostPlatform.absoluteTargetSysRoot}/include")
            add("-isystem")
            add("${nativeDependencies.hostPlatform.absoluteTargetSysRoot}/x86_64-w64-mingw32/include")
        }
    })
    cppCompilerArgs.set(buildList {
        add("-std=c++11")
        if (PlatformInfo.isLinux()) {
            add("-stdlib++-isystem")
            add("$cpfLlvmHome/include/x86_64-unknown-linux-gnu/c++/v1")
            add("-stdlib++-isystem")
            add("$cpfLlvmHome/include/c++/v1")
        } else if (PlatformInfo.isWindows()) {
            add("-nostdinc++")
            add("-isystem")
            add("$cpfLlvmHome/include/c++/v1")
            add("-target")
            add("x86_64-pc-windows-gnu")
            add("-isystem")
            add("${nativeDependencies.hostPlatform.absoluteTargetSysRoot}/include")
            add("-isystem")
            add("${nativeDependencies.hostPlatform.absoluteTargetSysRoot}/x86_64-w64-mingw32/include")
        }
    })
    selfHeaders.set(emptyList<String>())
    // Compile stubs against community LLVM headers (same as the reused C stubs / compiler bindings).
    systemIncludeDirs.set(listOf("${nativeDependencies.llvmPath}/include"))
    linkerArgs.set(buildList {
        add("-fvisibility-inlines-hidden")
        addAll(listOf("-Wall", "-W", "-Wno-unused-parameter", "-Wwrite-strings", "-Wcast-qual", "-Wmissing-field-initializers"))
        addAll(listOf("-pedantic", "-Wno-long-long", "-Wcovered-switch-default", "-Wnon-virtual-dtor", "-Wdelete-non-virtual-dtor"))
        add("-std=c++17")
        addAll(listOf("-DNDEBUG", "-D__STDC_CONSTANT_MACROS", "-D__STDC_FORMAT_MACROS", "-D__STDC_LIMIT_MACROS"))

        if (PlatformInfo.isMac()) {
            addAll(listOf("-Wl,-search_paths_first", "-Wl,-headerpad_max_install_names"))
            addAll(listOf("-lpthread", "-lz", "-lm", "-lcurses", "-Wl,-U,_futimens", "-Wl,-U,_LLVMDumpType"))
            add("-Wl,-exported_symbols_list,llvm.list")
            // Enforce linking with sysroot libc++ rather than LLVM-bundled libc++.
            add("-L${nativeDependencies.hostPlatform.absoluteTargetSysRoot}/usr/lib")
        } else if (PlatformInfo.isLinux()) {
            add("-fuse-ld=$cpfLlvmHome/bin/ld.lld")
            val cpfLibcxxDir = "$cpfLlvmHome/lib/x86_64-unknown-linux-gnu"
            add("-stdlib=libc++")
            add("-L$cpfLibcxxDir")
            // libLLVM*.a from a ThinLTO cpf build is bitcode. Link the dylib that
            // the LLVM build already codegen'd, and load it from $ORIGIN at runtime.
            add("$cpfLlvmHome/lib/$llvmSharedSoname")
            add("-Wl,-rpath,\$ORIGIN")
            add("-Wl,-z,noexecstack")
            addAll(listOf("-lrt", "-ldl", "-lpthread", "-lz", "-lm"))
        } else if (PlatformInfo.isWindows()) {
            add("-target")
            add("x86_64-pc-windows-gnu")
            add("-L${nativeDependencies.hostPlatform.absoluteTargetSysRoot}/lib/gcc/x86_64-w64-mingw32/9.2.0")
            add("-L${nativeDependencies.hostPlatform.absoluteTargetSysRoot}/x86_64-w64-mingw32/lib")
            add("-nostdlib++")
            add("$cpfLlvmHome/lib/libc++.a")
            add("$cpfLlvmHome/lib/libc++abi.a")
            add("$cpfLlvmHome/lib/libunwind.a")
            add("-Wl,/WHOLEARCHIVE:$cpfLlvmHome/lib/libLLVMCore.a")
            add("$cpfLlvmHome/lib/clang/19/lib/windows/libclang_rt.builtins-x86_64.a")
            val mingw = nativeDependencies.hostPlatform.absoluteTargetSysRoot
            add("$mingw/lib/gcc/x86_64-w64-mingw32/9.2.0/libssp.a")
            add("$mingw/x86_64-w64-mingw32/lib/libucrt.a")
            add("$mingw/x86_64-w64-mingw32/lib/libvcruntime140_app.a")
            add("$mingw/lib/libz.a")
            addAll(listOf("-lpsapi", "-lshell32", "-lole32", "-luuid", "-ladvapi32", "-lntdll"))
            add("-static-libgcc")
            add("$mingw/x86_64-w64-mingw32/lib/libwinpthread.a")
        }
    })
    additionalLinkedStaticLibraries.set(buildList {
        if (PlatformInfo.isLinux()) {
            return@buildList
        }
        val llvmLibs = if (PlatformInfo.isMac()) {
            "-lLLVMMipsDisassembler -lLLVMMipsAsmParser -lLLVMMipsCodeGen -lLLVMMipsDesc -lLLVMMipsInfo -lLLVMX86TargetMCA -lLLVMMCA -lLLVMX86Disassembler -lLLVMX86AsmParser -lLLVMX86CodeGen -lLLVMX86Desc -lLLVMX86Info -lLLVMAArch64Disassembler -lLLVMAArch64AsmParser -lLLVMAArch64CodeGen -lLLVMAArch64Desc -lLLVMAArch64Utils -lLLVMAArch64Info -lLLVMARMDisassembler -lLLVMARMAsmParser -lLLVMARMCodeGen -lLLVMAsmPrinter -lLLVMARMDesc -lLLVMMCDisassembler -lLLVMARMUtils -lLLVMARMInfo -lLLVMLTO -lLLVMRemoteCachingService -lLLVMRemoteNullService -lLLVMPasses -lLLVMInterop -lLLVMIRPrinter -lLLVMHipStdPar -lLLVMCoroutines -lLLVMGlobalISel -lLLVMSelectionDAG -lLLVMCFGuard -lLLVMExtensions -lLLVMCodeGen -lLLVMMCCAS -lLLVMObjCARCOpts -lLLVMCodeGenTypes -lLLVMipo -lLLVMInstrumentation -lLLVMVectorize -lLLVMSandboxIR -lLLVMFrontendOpenMP -lLLVMFrontendOffloading -lLLVMObjectYAML -lLLVMScalarOpts -lLLVMInstCombine -lLLVMAggressiveInstCombine -lLLVMTarget -lLLVMLinker -lLLVMTransformUtils -lLLVMBitWriter -lLLVMAnalysis -lLLVMProfileData -lLLVMSymbolize -lLLVMDebugInfoBTF -lLLVMDebugInfoPDB -lLLVMDebugInfoMSF -lLLVMDebugInfoCodeView -lLLVMDebugInfoGSYM -lLLVMDebugInfoDWARF -lLLVMObject -lLLVMTextAPI -lLLVMMCParser -lLLVMIRReader -lLLVMAsmParser -lLLVMMC -lLLVMCASUtil -lLLVMCAS -lLLVMBitReader -lLLVMCore -lLLVMRemarks -lLLVMBitstreamReader -lLLVMBinaryFormat -lLLVMTargetParser -lLLVMSupport -lLLVMDemangle"
        } else if (PlatformInfo.isWindows()) {
            "-lLLVMX86TargetMCA -lLLVMMCA -lLLVMX86Disassembler -lLLVMX86AsmParser -lLLVMX86CodeGen -lLLVMX86Desc -lLLVMX86Info -lLLVMAArch64Disassembler -lLLVMAArch64AsmParser -lLLVMAArch64CodeGen -lLLVMAArch64Desc -lLLVMAArch64Utils -lLLVMAArch64Info -lLLVMARMDisassembler -lLLVMARMAsmParser -lLLVMARMCodeGen -lLLVMAsmPrinter -lLLVMARMDesc -lLLVMMCDisassembler -lLLVMARMUtils -lLLVMARMInfo -lLLVMLTO -lLLVMRemoteCachingService -lLLVMRemoteNullService -lLLVMPasses -lLLVMInterop -lLLVMIRPrinter -lLLVMHipStdPar -lLLVMCoroutines -lLLVMGlobalISel -lLLVMSelectionDAG -lLLVMCFGuard -lLLVMExtensions -lLLVMCodeGen -lLLVMMCCAS -lLLVMObjCARCOpts -lLLVMCodeGenTypes -lLLVMipo -lLLVMInstrumentation -lLLVMVectorize -lLLVMSandboxIR -lLLVMFrontendOpenMP -lLLVMFrontendOffloading -lLLVMObjectYAML -lLLVMScalarOpts -lLLVMInstCombine -lLLVMAggressiveInstCombine -lLLVMTarget -lLLVMLinker -lLLVMTransformUtils -lLLVMBitWriter -lLLVMAnalysis -lLLVMProfileData -lLLVMSymbolize -lLLVMDebugInfoBTF -lLLVMDebugInfoPDB -lLLVMDebugInfoMSF -lLLVMDebugInfoCodeView -lLLVMDebugInfoGSYM -lLLVMDebugInfoDWARF -lLLVMObject -lLLVMTextAPI -lLLVMMCParser -lLLVMIRReader -lLLVMAsmParser -lLLVMMC -lLLVMCASUtil -lLLVMCAS -lLLVMBitReader -lLLVMCore -lLLVMRemarks -lLLVMBitstreamReader -lLLVMBinaryFormat -lLLVMTargetParser -lLLVMSupport -lLLVMDemangle"
        } else {
            error("Unsupported host platform")
        }
        (listOf("-lLLVMCoverage") + llvmLibs.split(" ")).mapTo(this) {
            val name = it.removePrefix("-l")
            if (PlatformInfo.isWindows()) {
                "$cpfLlvmHome/lib/lib$name.a"
            } else {
                "$cpfLlvmHome/lib/${lib(name)}"
            }
        }
    })
}

// Prefer already-downloaded cpf under ~/.konan; otherwise require host platform deps first.
// Full ohos target download happens when runtime/ohos tasks run.
// Avoid Project.file()/doFirst script captures — they break configuration cache.
val cpfLlvm = nativeDependencies.targetDependency(
    platformManager.enabled.first { it.family == Family.OHOS }
)

if (PlatformInfo.isLinux()) {
    val cpfLibcxxDir = "$cpfLlvmHome/lib/x86_64-unknown-linux-gnu"
    val llvmInteropRuntimeLibs by tasks.registering(Sync::class) {
        dependsOn(cpfLlvm)
        from(HostLibcxxRuntimeLibraries.SONAMES.map { "$cpfLibcxxDir/$it" })
        from("$cpfLlvmHome/lib/$llvmSharedSoname")
        into(layout.buildDirectory.dir("llvmInteropRuntimeLibs"))
    }

    artifacts {
        (HostLibcxxRuntimeLibraries.SONAMES + llvmSharedSoname).forEach { library ->
            add("cppRuntimeElements", llvmInteropRuntimeLibs.map { it.destinationDir.resolve(library) })
        }
    }
}

tasks.matching { it.name.startsWith("libllvmstubs-ohos") || it.name == "llvmstubs" || it.name.startsWith("llvmstubs.") }.configureEach {
    dependsOn(nativeDependencies.hostPlatformDependency)
    dependsOn(nativeDependencies.llvmDependency)
    dependsOn(cpfLlvm)
    dependsOn(communityGenInteropStubs)
}

tasks.withType<ToolExecutionTask>().configureEach {
    dependsOn(cpfLlvm)
}

afterEvaluate {
    tasks.withType<ToolExecutionTask>().configureEach {
        val exeName = File(cmd).name
        if (exeName.startsWith("clang")) {
            cmd = "$cpfLlvmHome/bin/$exeName"
        }
    }
}

projectTests {
    testTask(jUnitMode = JUnitMode.JUnit5)
}
