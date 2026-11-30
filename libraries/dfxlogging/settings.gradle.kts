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
 * Standalone build for the OHOS DFX logging module.
 *
 * The module ships to consumers by path: the sample application includes it with
 *     include(":dfxlogging")
 *     project(":dfxlogging").projectDir = file("../kotlin/libraries/dfxlogging")
 * and resolves the dependency versions from its own version catalog. That build ignores this
 * file, so the module keeps working there unchanged.
 *
 * This settings file covers the other case: configuring and compiling the module straight from
 * this repository, without the sample, so its sources can be checked on their own:
 *
 *     DFX_MAVEN_REPO=<url> ./gradlew -p libraries/dfxlogging compileKotlinOhosArm64 \
 *         -Pkotlin.native.home=$PWD/kotlin-native/dist
 *
 * Two things the sample build declares and a standalone build has to be told:
 *   - the repository: the Kotlin OHOS fork, Kermit and kotlinx-coroutines live in the internal
 *     repository rather than Maven Central, so pass -Pdfx.maven.repo=<url> or DFX_MAVEN_REPO;
 *   - the Kotlin/Native distribution: the OHOS plugin is built from this repository, so point
 *     kotlin.native.home at kotlin-native/dist instead of a published prebuilt.
 */

pluginManagement {
    repositories {
        mavenLocal()
        (providers.gradleProperty("dfx.maven.repo").orNull
            ?: providers.environmentVariable("DFX_MAVEN_REPO").orNull)?.let { maven(url = uri(it)) }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    val dfxMavenRepo: String? = providers.gradleProperty("dfx.maven.repo").orNull
        ?: providers.environmentVariable("DFX_MAVEN_REPO").orNull
    repositories {
        mavenLocal()
        if (dfxMavenRepo != null) {
            maven(url = uri(dfxMavenRepo))
        }
        mavenCentral()
    }
}

rootProject.name = "dfxlogging"
