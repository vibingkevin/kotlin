/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 */

@file:Suppress("DSL_SCOPE_VIOLATION")

group = providers.gradleProperty("ARTIFACT_GROUP").getOrElse("org.jetbrains.kotlin.dfx")
version = providers.gradleProperty("ARTIFACT_VERSION").getOrElse("0.1.0-SNAPSHOT")

plugins {
    alias(libs.plugins.kotlin.jvm)
    `java-gradle-plugin`
    `maven-publish`
}

java {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
}

kotlin {
    jvmToolchain(11)
    compilerOptions {
        freeCompilerArgs.add("-Xcontext-parameters")
    }
}

gradlePlugin {
    plugins {
        create("leakcanaryKcp") {
            id = "org.jetbrains.kotlin.dfx.leakcanary"
            implementationClass = "org.jetbrains.kotlin.dfx.leakcanary.kcp.gradle.LeakCanaryKcpGradlePlugin"
            displayName = "OHOS KMP DFX LeakCanary KCP"
            description = "Compiler plugin that instruments Compose remember() with TrackRemember"
        }
    }
}

dependencies {
    compileOnly(gradleApi())
    compileOnly(libs.kotlin.compiler.embeddable)
    compileOnly(libs.kotlin.gradle.plugin.api)
}

publishing {
    publications {
        create<MavenPublication>("maven") {
            from(components["java"])
            artifactId = "leakcanary-kcp"
        }
    }
}
