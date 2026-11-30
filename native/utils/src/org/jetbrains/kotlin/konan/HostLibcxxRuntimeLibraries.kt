/*
 * Copyright (C) 2026 Eazytec Co., Ltd. All rights reserved.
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

package org.jetbrains.kotlin.konan

/**
 * Sonames shipped next to libllvmstubs-ohos on Linux.
 * Used when unpacking JNI stub libs ([kotlinx.cinterop] host loader) and in Gradle
 * (`:kotlin-native:llvmInteropOhos`).
 *
 * [LLVM_SHARED_SONAME] is the cpf libLLVM dylib (SOVERSION 19.1). The component
 * static archives are ThinLTO bitcode and are not linked into the stubs.
 */
object HostLibcxxRuntimeLibraries {
    val SONAMES: List<String> = listOf("libc++.so.1", "libc++abi.so.1", "libunwind.so.1")
    const val LLVM_SHARED_SONAME: String = "libLLVM.so.19.1"
}
