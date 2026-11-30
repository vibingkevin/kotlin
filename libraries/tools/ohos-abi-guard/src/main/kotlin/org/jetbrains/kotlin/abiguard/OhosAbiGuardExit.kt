/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the license/LICENSE.txt file.
 */

package org.jetbrains.kotlin.abiguard

internal object OhosAbiGuardExit {
    const val OK = 0
    const val ABI = 1
    const val ENV = 2
}

internal class OhosAbiGuardEnvException(message: String) : RuntimeException(message)

internal fun configError(message: String): Nothing = throw OhosAbiGuardEnvException(message)
