/*
 * Copyright (C) 2026 Huawei Device Co., Ltd.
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

/*
 * OHOS KMP DFX Logging - OHOS-only KMP library.
 * Included from the sample repo: projectDir = ../kotlin/libraries/dfxlogging
 *
 * Dependencies come from the consuming build's version catalog (kermit,
 * kotlinx.coroutines.core, plugins.kotlinMultiplatform). That catalog is also what makes the
 * module buildable on its own: the module ships an equivalent catalog plus a settings file next
 * to this script, so it can be compiled straight from this repository - see settings.gradle.kts
 * here for the two properties a standalone build has to supply.
 *
 * Unified logging adapter - the OHOS sink for the third-party Kermit facade.
 *   - The API facade is provided by co.touchlab:kermit (one API across all targets).
 *   - This module only implements Kermit's LogWriter hook and fans out to two sinks:
 *     hilog (HiLogWriter) and the DFX panel (DfxWriter).
 *   - Zero changes to the third-party library; zero changes to the runtime.
 *
 * Only ohosArm64 / ohosX64 are built: the writers stay out of the stdlib, which sidesteps
 * the linux_arm32_hfp target in the stdlib's 23-target matrix having no matching artifact.
 *
 * Target note: the Kermit OH fork publishes ohosArm64 only - there is no ohosX64 variant on
 * the internal Nexus. The x64 target stays declared so consumers' ohosX64 source sets keep
 * resolving this module, but it carries no Kermit code until the library ships an x64
 * artifact. See the ohosX64Main source set comment below.
 */

plugins {
    alias(libs.plugins.kotlinMultiplatform)
}

group = "org.jetbrains.kotlin.dfx"
version = "0.1.0-SNAPSHOT"

kotlin {
    compilerOptions {
        freeCompilerArgs.add("-Xallow-kotlin-package")
    }

    ohosArm64 {
        compilations.getByName("main").cinterops.create("dfxlog") {
            defFile(project.file("src/nativeInterop/cinterop/dfxlog.def"))
            includeDirs(project.file("src/nativeInterop/cinterop/include"))
            compilerOpts("-I" + project.file("src/nativeInterop/cinterop/include").absolutePath)
        }
        compilations.getByName("main").cinterops.create("hilog") {
            defFile(project.file("src/nativeInterop/cinterop/hilog.def"))
            includeDirs(project.file("src/nativeInterop/cinterop/include"))
            compilerOpts("-I" + project.file("src/nativeInterop/cinterop/include").absolutePath)
        }
    }
    ohosX64 {
        compilations.getByName("main").cinterops.create("dfxlog") {
            defFile(project.file("src/nativeInterop/cinterop/dfxlog.def"))
            includeDirs(project.file("src/nativeInterop/cinterop/include"))
            compilerOpts("-I" + project.file("src/nativeInterop/cinterop/include").absolutePath)
        }
        compilations.getByName("main").cinterops.create("hilog") {
            defFile(project.file("src/nativeInterop/cinterop/hilog.def"))
            includeDirs(project.file("src/nativeInterop/cinterop/include"))
            compilerOpts("-I" + project.file("src/nativeInterop/cinterop/include").absolutePath)
        }
    }

    sourceSets {
        // Kermit is wired to the ohos-specific source sets rather than commonMain:
        // the consumer sample has ios/commonMain source sets, and a commonMain transitive
        // dependency would make the KMP dependency checker demand ios variants of
        // kermit, breaking resolution. The writers only compile for ohos targets, so the
        // ohos source sets are also the semantically correct home for them.
        // Only ohosArm64Main gets the sources and the dependency: Kermit publishes no
        // ohosX64 artifact, and adding it to ohosX64Main would fail resolution outright.
        // The default hierarchy template in Kotlin 2.4 creates an intermediate ohosMain source
        // set for ohosArm64/ohosX64 automatically, which puts src/ohosMain/kotlin into both
        // source sets -> "can be a part of only one module".
        // Kermit only ships arm64 artifacts, so the writer lives in the target-specific source
        // set src/ohosArm64Main/kotlin (already a default source dir of ohosArm64Main).
        val ohosArm64Main by getting {
            dependencies {
                api(libs.kermit)
                // SR006: coroutine Job resolvers are installed from here so applications do not
                // need to add any DFX-specific code of their own.
                implementation(libs.kotlinx.coroutines.core)
            }
        }
        val ohosX64Main by getting {
            // Intentionally empty: no Kermit dependency and no writers, because the library
            // publishes no ohosX64 variant yet. When the x64 artifact lands on the internal
            // Nexus, add the dependency + srcDir here (or hoist both into a shared ohosMain
            // source set that both targets depend on).
        }
    }
}
