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
// KIND: STANDALONE
// DISABLE_NATIVE: isAppleTarget=true
// DISABLE_NATIVE: targetFamily=LINUX
// DISABLE_NATIVE: targetFamily=MINGW
// DISABLE_NATIVE: targetFamily=ANDROID
// DISABLE_NATIVE: gcType=NOOP
// FREE_COMPILER_ARGS: -opt-in=kotlin.native.runtime.NativeRuntimeApi,kotlin.ExperimentalStdlibApi,kotlinx.cinterop.ExperimentalForeignApi

// Regression test for the String allocated by Kotlin_napi_get_kotlin_string_utf16 (NapiInterface.cpp) being
// unprotected while the thread is in kNative state filling it through napi_get_value_string_utf16.
//
// The test calls the real runtime function through getStringFromValue. Only the NAPI call below it is replaced: the
// definition in the .def file wins over libace_napi at link time, so no ArkTS VM is needed and a GC runs at the exact
// moment the race needs, instead of relying on concurrent timing.
//
// When the caller uses the result only as a temporary, the call site's stackmap does not list the return slot. If the
// String is reachable through that slot only, the GC frees it, and the write into its buffer hits released memory: the
// String is large, so it has its own page and the process dies with SIGSEGV instead of silently corrupting a neighbour.

// MODULE: cinterop
// FILE: napi_string_hook.def
headerFilter = NOTHING
---
typedef int (*napi_string_hook_t)(void*, void*, unsigned short*, unsigned long, unsigned long*);

static napi_string_hook_t hook_impl;

static void set_napi_string_hook(napi_string_hook_t hook) {
    hook_impl = hook;
}

__attribute__((used)) int napi_get_value_string_utf16(
        void* env, void* value, unsigned short* buf, unsigned long size, unsigned long* result) {
    return hook_impl(env, value, buf, size, result);
}

// MODULE: main(cinterop)
// FILE: main.kt
@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

import kotlin.native.runtime.GC
import kotlin.native.runtime.StringProxyConfig
import kotlin.test.*
import kotlinx.cinterop.*
import napi_string_hook.*

private const val NAPI_OK = 0
private const val STRING_LENGTH = 8 * 1024 * 1024
private const val ROUNDS = 3

private val fakeNapiHandle = 0x1000L.toCPointer<ByteVar>()!!.rawValue
private var fillWindows = 0

private fun charAt(index: Int): Char = 'A' + index % 26

// Runs inside the runtime's kNative window, through a regular C-to-Kotlin bridge.
private fun fakeGetValueStringUtf16(buffer: CPointer<UShortVar>?, result: CPointer<ULongVar>?): Int {
    result!!.pointed.value = STRING_LENGTH.toULong()
    // A null buffer is the length query, which happens before the String exists.
    if (buffer != null) {
        fillWindows++
        GC.collect()
        for (i in 0 until STRING_LENGTH) {
            buffer[i] = charAt(i).code.toUShort()
        }
    }
    return NAPI_OK
}

private fun lengthOfTemporaryResult(): Int = getStringFromValue(fakeNapiHandle, fakeNapiHandle).length

private fun assertContent(string: String) {
    assertEquals(STRING_LENGTH, string.length)
    for (i in 0 until STRING_LENGTH) {
        if (string[i] != charAt(i)) fail("Wrong char at $i: ${string[i]}")
    }
}

private inline fun withHook(block: () -> Unit) {
    // Strings below this length are copied. Otherwise the runtime takes the zero-copy path, which needs a real VM.
    val savedMinLength = StringProxyConfig.minArkStringLength
    StringProxyConfig.minArkStringLength = Int.MAX_VALUE
    set_napi_string_hook(staticCFunction { _, _, buffer, _, result -> fakeGetValueStringUtf16(buffer, result) })
    fillWindows = 0
    try {
        block()
    } finally {
        StringProxyConfig.minArkStringLength = savedMinLength
    }
}

@Test
fun temporaryResultSurvivesGcDuringFill() = withHook {
    repeat(ROUNDS) {
        assertEquals(STRING_LENGTH, lengthOfTemporaryResult())
    }
    assertEquals(ROUNDS, fillWindows, "Each conversion must go through the copy path")
}

@Test
fun usedResultKeepsContentAfterGcDuringFill() = withHook {
    repeat(ROUNDS) {
        assertContent(getStringFromValue(fakeNapiHandle, fakeNapiHandle))
    }
    assertEquals(ROUNDS, fillWindows, "Each conversion must go through the copy path")
}
