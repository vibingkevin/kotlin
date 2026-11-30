/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 */

/*
 * OHOS KMP DFX LeakCanary - OHOS-only KMP library.
 * Included from cpf-sample: projectDir = ../kotlin/libraries/leakcanary
 */

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

group = "org.jetbrains.kotlin.dfx"
version = "0.1.0-SNAPSHOT"

kotlin {
    // NOTE: the leakcanary library must not turn on device-side symbolication for its consumers.
    // -Xbinary=sourceInfoType=libbacktrace propagates to the final app link and would defeat
    // release stripping (it links source_info_libbacktrace + libbacktrace and keeps debug data).
    // Symbolization now happens on the host, driven by the app's release build configuration.
    ohosArm64 {
    }
    ohosX64 {
    }

    // SR007: the ENABLE_LEAK_WATCH_HOOKS switch (spec wording). Defaults to 1 (Debug/Profile);
    // the build property -Pkotlin.dfx.leakWatchHooks=false generates false and short-circuits the monitoring entry point.
    val leakWatchHooks = (project.findProperty("kotlin.dfx.leakWatchHooks") as? String)?.toBooleanStrictOrNull() ?: true
    val generatedDir = layout.buildDirectory.dir("generated/leakHooks/kotlin").get().asFile
    // Generated at configuration time (the value comes from a gradle property; no task-dependency graph needed)
    generatedDir.mkdirs()
    val outFile = File(generatedDir, "kotlin/dfx/leakcanary/internal/LeakHooksEnabled.kt")
    outFile.parentFile.mkdirs()
    outFile.writeText(
        "// Generated (configuration phase) - do not edit.\n" +
            "package kotlin.dfx.leakcanary.internal\n\n" +
            "/** ENABLE_LEAK_WATCH_HOOKS (spec SR007): defaults to 1. */\n" +
            "internal const val LEAK_WATCH_HOOKS_ENABLED = $leakWatchHooks\n",
    )

    compilerOptions {
        // kotlin.dfx.* packages (the LeakHooksEnabled generated file and the API surface):
        // allow the kotlin package prefix, same as the runtime stdlib build does.
        freeCompilerArgs.add("-Xallow-kotlin-package")
    }

    sourceSets {
        val commonMain by getting {
            dependencies {
                api(compose.runtime)
                implementation(libs.kotlinx.coroutines.core)
            }
        }
        val ohosMain by creating {
            dependsOn(commonMain)
            kotlin.srcDir("src/ohosMain/kotlin")
            kotlin.srcDir(generatedDir)
        }
        val ohosArm64Main by getting {
            dependsOn(ohosMain)
        }
        val ohosX64Main by getting {
            dependsOn(ohosMain)
        }
    }
}
