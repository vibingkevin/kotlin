/*
 * Copyright 2010-2021 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin

import org.gradle.api.Action
import org.gradle.process.ExecOperations
import org.gradle.process.ExecResult
import org.gradle.process.ExecSpec
import org.jetbrains.kotlin.konan.target.Family
import org.jetbrains.kotlin.konan.target.KonanTarget
import org.jetbrains.kotlin.konan.target.PlatformManager

fun PlatformManager.resolveLlvmUtility(utility: String): String =
        resolveLlvmUtility(utility, target = null)

fun PlatformManager.resolveLlvmUtility(utility: String, target: KonanTarget?): String {
    val llvmHome = if (target?.family == Family.OHOS) {
        platform(target).absoluteLlvmHome
    } else {
        hostPlatform.absoluteLlvmHome
    }
    return "$llvmHome/bin/$utility"
}

fun ExecOperations.execLlvmUtility(platformManager: PlatformManager, utility: String, action: Action<in ExecSpec>): ExecResult =
        execLlvmUtility(platformManager, utility, target = null, action)

fun ExecOperations.execLlvmUtility(
        platformManager: PlatformManager,
        utility: String,
        target: KonanTarget?,
        action: Action<in ExecSpec>,
): ExecResult = exec {
    action.execute(this)
    executable = platformManager.resolveLlvmUtility(utility, target)
}