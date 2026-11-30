/*
 * Copyright 2010-2019 JetBrains s.r.o.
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
import org.jetbrains.kotlin.cpp.CppUsage
import org.jetbrains.kotlin.tools.lib
import org.jetbrains.kotlin.konan.target.Family
import org.jetbrains.kotlin.konan.target.HostManager
import org.jetbrains.kotlin.konan.target.KonanTarget
import org.jetbrains.kotlin.konan.target.TargetWithSanitizer
import org.jetbrains.kotlin.tools.ToolExecutionTask

plugins {
    id("common-configuration")
    id("test-federation-convention")
    id("com.autonomousapps.dependency-analysis")
    id("native")
}

// Disambiguate community vs OHOS/cpf link archives (same host target, different LLVM).
val llvmFlavorAttribute: Attribute<String> = Attribute.of("org.jetbrains.kotlin.llvm.flavor", String::class.java)

val library = lib("debugInfo")
val libraryOhos = lib("debugInfo-ohos")

// cpf-llvm for OHOS stubs; must match kotlin.native.llvm.ohos.* / libllvmstubs-ohos.
val ohosLlvmAddress = property("kotlin.native.llvm.ohos.${HostManager.host.name}.dev") as? String
    ?: error("Missing kotlin.native.llvm.ohos.${HostManager.host.name}.dev")
val ohosLlvmHome = "${nativeDependencies.nativeDependenciesRoot}/${ohosLlvmAddress.substringAfterLast("/")}"

native {
    val obj = if (HostManager.hostIsMingw) "obj" else "o"
    val cxxStandard = 17
    val llvmIncludeDir = "${llvmDir}/include"
    val ohosLlvmIncludeDir = "$ohosLlvmHome/include"

    val cxxflags = listOf(
            "--std=c++${cxxStandard}",
            "-I${llvmIncludeDir}",
            "-I${projectDir}/src/main/include",
            *reproducibilityCompilerFlags,
    )
    val cxxflagsOhos = mutableListOf(
            "--std=c++${cxxStandard}",
            "-I${ohosLlvmIncludeDir}",
            "-I${projectDir}/src/main/include",
            *reproducibilityCompilerFlags,
    )
    if (HostManager.host.family == Family.LINUX) {
        cxxflagsOhos += "-stdlib++-isystem"
        cxxflagsOhos += "$ohosLlvmHome/include/x86_64-unknown-linux-gnu/c++/v1"
        cxxflagsOhos += "-stdlib++-isystem"
        cxxflagsOhos += "$ohosLlvmHome/include/c++/v1"
    } else if (HostManager.host.family == Family.MINGW) {
        cxxflagsOhos += "-nostdinc++"
        cxxflagsOhos += "-isystem"
        cxxflagsOhos += "$ohosLlvmHome/include/c++/v1"
        cxxflagsOhos += "-target"
        cxxflagsOhos += "x86_64-pc-windows-gnu"
        cxxflagsOhos += "-isystem"
        cxxflagsOhos += "${hostPlatform.absoluteTargetSysRoot}/include"
        cxxflagsOhos += "-isystem"
        cxxflagsOhos += "${hostPlatform.absoluteTargetSysRoot}/x86_64-w64-mingw32/include"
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
        platformManager.enabled.first { it.family == Family.OHOS }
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

    // FIXME: Migrate to the compilation database approach when the clang calls are removed
    tasks.register("generateCMakeLists") {
        doLast {
            projectDir.resolve("CMakeLists.txt").writeText(
                """
                cmake_minimum_required(VERSION 3.26)
                project(llvmDebugInfoC)
                
                set(CMAKE_CXX_STANDARD ${cxxStandard})

                include_directories(${llvmIncludeDir})
                include_directories(src/main/include)
                
                add_library(
                        llvmDebugInfoC
                        src/main/cpp/DebugInfoC.cpp
                )
                """.trimIndent()
            )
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
