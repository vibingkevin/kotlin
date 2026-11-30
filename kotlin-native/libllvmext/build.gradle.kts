/*
 * Copyright 2010-2017 JetBrains s.r.o.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

import org.gradle.api.attributes.Attribute
import org.gradle.kotlin.dsl.named
import org.jetbrains.kotlin.tools.lib
import org.jetbrains.kotlin.tools.solib
import org.jetbrains.kotlin.*
import org.jetbrains.kotlin.cpp.CppUsage
import org.jetbrains.kotlin.konan.target.Family.*
import org.jetbrains.kotlin.konan.target.HostManager
import org.jetbrains.kotlin.konan.target.KonanTarget
import org.jetbrains.kotlin.konan.target.TargetWithSanitizer
import org.jetbrains.kotlin.tools.ToolExecutionTask

plugins {
    id("common-configuration")
    id("test-federation-convention")
    id("com.autonomousapps.dependency-analysis")
    kotlin("jvm")
    id("kotlin.native.build-tools-conventions")
    id("native")
    id("native-dependencies")
    id("git-clang-format")
    id("java-test-fixtures")
    id("project-tests-convention")
    id("test-inputs-check-v2")
}

// Disambiguate community vs OHOS/cpf link archives (same host target, different LLVM).
val llvmFlavorAttribute: Attribute<String> = Attribute.of("org.jetbrains.kotlin.llvm.flavor", String::class.java)

val library = lib("llvmext")
val libraryOhos = lib("llvmext-ohos")
val kotlinLlvmPlugin = solib("LLVMKotlin") // standard LLVM naming

val ohosLlvmAddress = property("kotlin.native.llvm.ohos.${HostManager.host.name}.dev") as? String
    ?: error("Missing kotlin.native.llvm.ohos.${HostManager.host.name}.dev")
val ohosLlvmHome = "${nativeDependencies.nativeDependenciesRoot}/${ohosLlvmAddress.substringAfterLast("/")}"

native {
    val obj = if (HostManager.hostIsMingw) "obj" else "o"
    val hostDefines = when (org.jetbrains.kotlin.konan.target.HostManager.host.family) {
        LINUX -> listOf("-DKONAN_LINUX=1")
        MINGW -> listOf("-DKONAN_WINDOWS=1", "-Wno-unused-command-line-argument")
        OSX -> listOf("-DKONAN_MACOS=1")
        else -> emptyList()
    }
    val cxxflags = mutableListOf(
            // Using the same flags as the release llvm build.
            // But only keep -Wall diagnostics.
            "-Wall",
            "-O3",
            "-DNDEBUG",
            "-std=c++17",
            "-fno-exceptions",
            "-funwind-tables",
            "-fno-rtti",
            "-Werror", // fail on any warning, or we won't ever catch them
            "-I${llvmDir}/include",
            "-Isrc/main/include",
            *reproducibilityCompilerFlags,
    ).also { it.addAll(hostDefines) }
    val cxxflagsOhos = mutableListOf(
            "-Wall",
            "-O3",
            "-DNDEBUG",
            "-std=c++17",
            "-fno-exceptions",
            "-funwind-tables",
            "-fno-rtti",
            "-Werror",
            "-I$ohosLlvmHome/include",
            "-Isrc/main/include",
            // Mark this as the CPF/OHOS flavor, compiled against CPF's LLVM fork,
            // which carries the statepoint/precise-StackMap extensions (e.g.
            // PipelineTuningOptions::RunRewriteStatepointsForGC) that upstream
            // community LLVM does not have. Only the OHOS (cpf-llvm) flavor gets this
            // define; the community flavor (built against the default host LLVM) must
            // not reference those CPF-only APIs. See CAPIExtensions.cpp.
            "-DKONAN_CPF_OHOS=1",
            *reproducibilityCompilerFlags,
    ).also { it.addAll(hostDefines) }
    when (org.jetbrains.kotlin.konan.target.HostManager.host.family) {
        LINUX -> {
            cxxflagsOhos += "-DKONAN_LINUX=1"
            cxxflagsOhos += "-stdlib++-isystem"
            cxxflagsOhos += "$ohosLlvmHome/include/x86_64-unknown-linux-gnu/c++/v1"
            cxxflagsOhos += "-stdlib++-isystem"
            cxxflagsOhos += "$ohosLlvmHome/include/c++/v1"
        }
        MINGW -> {
            cxxflagsOhos += listOf(
                    "-DKONAN_WINDOWS=1",
                    "-nostdinc++",
                    "-isystem",
                    "$ohosLlvmHome/include/c++/v1",
                    "-target",
                    "x86_64-pc-windows-gnu",
                    "-isystem",
                    "${hostPlatform.absoluteTargetSysRoot}/include",
                    "-isystem",
                    "${hostPlatform.absoluteTargetSysRoot}/x86_64-w64-mingw32/include",
            )
        }
        OSX -> {
            cxxflags += "-DKONAN_MACOS=1"
        }
        else -> Unit
    }
    suffixes {
        (".cpp" to ".$obj") {
            tool(*hostPlatform.clangForJni.clangCXX("").toTypedArray())
            flags(*cxxflags.toTypedArray(), "-c", "-o", ruleOut(), ruleInFirst())
        }
        (".cpp" to ".ohos.$obj") {
            tool(*hostPlatform.clangForJni.clangCXX("").toTypedArray())
            flags(*cxxflagsOhos.toTypedArray(), "-c", "-o", ruleOut(), ruleInFirst())
        }
    }
    sourceSet {
        "main" {
            dir("src/main/cpp")
        }
        "main-ohos" {
            dir("src/main/cpp")
        }
    }
    val objSet = sourceSets["main"]!!.transform(".cpp" to ".$obj")
    val objSetOhos = sourceSets["main-ohos"]!!.transform(".cpp" to ".ohos.$obj")
    val cpfLlvm = nativeDependencies.targetDependency(
        platformManager.enabled.first { it.family == OHOS }
    )
    objSetOhos.implicitTasks().forEach { compileTask ->
        compileTask.configure {
            dependsOn(cpfLlvm)
        }
    }

    target(library, objSet) {
        tool(*hostPlatform.clangForJni.llvmAr("").toTypedArray())
        flags("-qcv", ruleOut(), *ruleInAll())
    }
    target(libraryOhos, objSetOhos) {
        tool(*hostPlatform.clangForJni.llvmAr("").toTypedArray())
        flags("-qcv", ruleOut(), *ruleInAll())
    }

    if (!HostManager.hostIsMingw) {
        // This plugin contains undefined symbols: to LLVM itself.
        // On macOS and Linux we can just advertise these symbols as undefined, on MinGW we can't
        // do that (not easily at any rage).
        // This plugin is currently only used for testing with `FileCheck`, and the passes work the
        // same way across all targets. So, let's just not build it for MinGW for the time being.
        target(kotlinLlvmPlugin, objSet) {
            tool(*hostPlatform.clangForJni.clangCXX("").toTypedArray())
            val ldflags = buildList {
                if (HostManager.hostIsMac) {
                    // The built dylib references llvm symbols.
                    add("-Wl,-undefined")
                    add("-Wl,dynamic_lookup")
                    // Set install_name to a non-absolute path.
                    add("-Wl,-install_name,@rpath/$kotlinLlvmPlugin")
                    // Unlike -ffile-prefix-map for clang, it's only possible to add a single directory for -oso_prefix:
                    // in the `ld_classic`, for example, see
                    // https://github.com/apple-oss-distributions/ld64/blob/1a4389663d65d6630e4b3e31ace2a86b6183b452/src/ld/Options.cpp#L4249
                    // Currently, we only need it for dependencies from inside the repo, so strip the root project's absolute path.
                    add("-Wl,-oso_prefix,${isolated.rootProject.projectDirectory.asFile}")
                }
            }
            flags("-shared", "-o", ruleOut(), *ruleInAll(), *ldflags.toTypedArray())
        }
    }
}

val cppApiElements by configurations.creating {
    isCanBeConsumed = true
    isCanBeResolved = false
    attributes {
        attribute(CppUsage.USAGE_ATTRIBUTE, objects.named(CppUsage.API))
        attribute(ArtifactTypeDefinition.ARTIFACT_TYPE_ATTRIBUTE, ArtifactTypeDefinition.DIRECTORY_TYPE)
    }
}

val cppLinkElements by configurations.creating {
    isCanBeConsumed = true
    isCanBeResolved = false
    attributes {
        attribute(CppUsage.USAGE_ATTRIBUTE, objects.named(CppUsage.LIBRARY_LINK))
        attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.LINK_ARCHIVE))
        attribute(TargetWithSanitizer.TARGET_ATTRIBUTE, TargetWithSanitizer.host)
        attribute(llvmFlavorAttribute, "community")
    }
}

val cppLinkElementsOhos by configurations.creating {
    isCanBeConsumed = true
    isCanBeResolved = false
    attributes {
        attribute(CppUsage.USAGE_ATTRIBUTE, objects.named(CppUsage.LIBRARY_LINK))
        attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.LINK_ARCHIVE))
        attribute(TargetWithSanitizer.TARGET_ATTRIBUTE, TargetWithSanitizer.host)
        attribute(llvmFlavorAttribute, "ohos")
    }
}

artifacts {
    add(cppApiElements.name, layout.projectDirectory.dir("src/main/include"))
    add(cppLinkElements.name, tasks.named<ToolExecutionTask>(library).map { it.output })
    add(cppLinkElementsOhos.name, tasks.named<ToolExecutionTask>(libraryOhos).map { it.output })
}

val printLlvmDir by tasks.registering {
    dependsOn(nativeDependencies.llvmDependency)
    doLast {
        println(nativeDependencies.llvmPath)
    }
}

val hostLlvmDistribution by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
}

dependencies {
    testFixturesApi(kotlinTest("junit5"))
    testFixturesApi(testFixtures(project(":compiler:test-infrastructure-utils")))
    testFixturesImplementation(testFixtures(project(":generators:test-generator")))
    testFixturesImplementation(project(":native:executors"))
    testFixturesImplementation(project(":native:kotlin-native-utils"))

    testRuntimeOnly(libs.junit.jupiter.engine)

    hostLlvmDistribution(project(":kotlin-native:dependencies", "llvmDevBinaryData"))
}

sourceSets {
    "main" { none() }
    "test" { projectDefault() }
    "testFixtures" { projectDefault() }
}

open class TestArgumentProvider @Inject constructor(
        objectFactory: ObjectFactory,
) : CommandLineArgumentProvider {

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE) // Only file contents matter for test execution.
    val llvmPlugin: RegularFileProperty = objectFactory.fileProperty()

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE) // Only paths within the directory matter.
    val llvmDistribution: ConfigurableFileCollection = objectFactory.fileCollection()

    override fun asArguments(): Iterable<String> = listOf(
            "-Dkotlin.llvmPlugin=${llvmPlugin.get().asFile}",
            "-Dkotlin.llvmDistribution=${llvmDistribution.singleFile}",
    )
}

tasks.register<Exec>("buildKonanLto") {
    group = "build"
    description = "Build the OHOS ThinLTO linker pass plugin and distributed backend worker."
    val outDir = layout.buildDirectory.dir("konan-lto")
    val source = layout.projectDirectory.dir("src/konanLto")
    inputs.dir("src/main/cpp")
    inputs.dir("src/main/include")
    dependsOn(nativeDependencies.targetDependency(platformManager.enabled.first { it.family == OHOS }))
    if (HostManager.hostIsMingw) {
        val windows = source.dir("windows")
        inputs.dir(windows)
        inputs.file("$ohosLlvmHome/bin/llvm-config.exe")
        dependsOn(nativeDependencies.targetDependency())
        outputs.files(listOf("konan-thin-lld.exe", "KotlinThinLTO.dll").map { name ->
            outDir.map { it.file(name) }
        })
        commandLine(
            "powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-File",
            windows.file("build.ps1").asFile.absolutePath, ohosLlvmHome,
            nativeDependencies.hostPlatform.absoluteTargetSysRoot, outDir.get().asFile.absolutePath,
        )
    } else {
        val script = source.file("build.sh")
        inputs.file(script)
        inputs.file("$ohosLlvmHome/bin/llvm-config")
        outputs.file(outDir.map {
            it.file(if (HostManager.hostIsMac) "libKotlinThinLTO.dylib" else "libKotlinThinLTO.so")
        })
        val arguments = mutableListOf("bash", script.asFile.absolutePath, ohosLlvmHome, outDir.get().asFile.absolutePath)
        val buildsWorker = HostManager.host in setOf(KonanTarget.MACOS_ARM64, KonanTarget.LINUX_X64)
        if (buildsWorker) {
            inputs.dir(source.dir("cpp"))
            outputs.file(outDir.map { it.file("konan-lto") })
            if (HostManager.hostIsLinux) {
                dependsOn(nativeDependencies.targetDependency())
                arguments += nativeDependencies.hostPlatform.absoluteTargetSysRoot
            }
        } else {
            arguments += "--plugin-only"
        }
        commandLine(arguments)
    }
}

// These orchestration tests use fake tools and need neither an OHOS SDK nor SSH.
val testKonanLtoBuild by tasks.registering(Exec::class) {
    group = "verification"
    description = "Test ThinLTO host tool build orchestration."
    commandLine("python3", layout.projectDirectory.file("src/konanLto/test_build.py").asFile.absolutePath)
    onlyIf { !HostManager.hostIsMingw }
}

val testThinLtoDistributor by tasks.registering(Exec::class) {
    group = "verification"
    description = "Test ThinLTO distribution, fallback and memory diagnostics."
    commandLine("python3", rootProject.file("kotlin-native/tools/thinlto-distributor/test_distributed.py").absolutePath)
    onlyIf { !HostManager.hostIsMingw }
}

tasks.named("check") {
    dependsOn(testKonanLtoBuild, testThinLtoDistributor)
}

projectTests {
    testData(project.isolated, "testData")
    testGenerator("org.jetbrains.kotlin.generators.tests.GenerateFileCheckTestsKt", generateTestsInBuildDirectory = true, configureTestDataCollection = {
        filePatterns.set(listOf("**/*.ll"))
    })
    testTask(jUnitMode = JUnitMode.JUnit5) {
        if (HostManager.hostIsMingw) {
            enabled = false
        } else {
            jvmArgumentProviders.add(objects.newInstance<TestArgumentProvider>().apply {
                llvmPlugin.fileProvider(tasks.named<ToolExecutionTask>(kotlinLlvmPlugin).map { it.output })
                llvmDistribution.from(hostLlvmDistribution)
            })
        }
    }
}
