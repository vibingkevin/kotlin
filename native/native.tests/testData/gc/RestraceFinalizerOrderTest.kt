/*
 * Copyright (c) 2026 Huawei Device Co., Ltd.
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
// TARGET_BACKEND: NATIVE
// Regression guard for SIGSEGV @0x14 in processSingle (CustomFinalizerProcessor.hpp).
// Bug: allocatedHeapSize was read AFTER RunFinalizers, which calls destroyMetaObject.
// Under PMCS concurrent GC, sweep can clear typeInfo_ between RunFinalizers and the
// size read, causing NULL pointer + 0x14 offset dereference.
// Fix: allocatedHeapSize must be read BEFORE RunFinalizers.
//
// Deterministic source-level check: when the C++ source tree is accessible at test
// runtime (host runs), verify that allocatedHeapSize appears textually BEFORE
// RunFinalizers in processSingle. On targets where the source tree is not present
// (e.g. OHOS device runs via hdc) the test is skipped.

import kotlin.test.*
import kotlinx.cinterop.*
import platform.posix.*

@OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
class RestraceFinalizerOrderTest {

    private fun logLine(msg: String) = println(msg)

    /** Path of the guarded runtime source, relative to the repository root. */
    private val runtimeSource = "kotlin-native/runtime/src/alloc/custom/cpp/CustomFinalizerProcessor.hpp"

    /**
     * Reads the runtime source file.
     *
     * Test binaries run with CWD = the executable's directory, deep inside
     * <repo>/native/native.tests/build/t/..., so climb up the directory tree and
     * probe for the source. KN_RUNTIME_SRC (absolute repo root) can be used as an
     * explicit override. Returns null when the source tree is unavailable
     * (e.g. on-device execution) — callers treat that as "skip", not failure.
     */
    private fun readRuntimeSource(): String? {
        val envRoot = getenv("KN_RUNTIME_SRC")?.toKString()?.takeIf { it.isNotEmpty() }
        val candidates = ArrayList<String>(11)
        if (envRoot != null) candidates.add("$envRoot/$runtimeSource")
        repeat(10) { up -> candidates.add("../".repeat(up) + runtimeSource) }

        val file = candidates.firstNotNullOfOrNull { fopen(it, "r") } ?: return null
        try {
            return buildString {
                memScoped {
                    val buf = allocArray<ByteVar>(4096)
                    while (fgets(buf, 4095, file) != null) {
                        append(buf.toKString())
                    }
                }
            }
        } finally {
            fclose(file)
        }
    }

    /**
     * Verify that allocatedHeapSize appears textually before RunFinalizers in
     * processSingle. This ordering prevents the SIGSEGV @0x14 crash on OHOS
     * restrace devices (see header comment).
     */
    @Test
    fun testSourceLevel_allocatedHeapSizeBeforeRunFinalizers() {
        val content = readRuntimeSource()
        if (content == null) {
            logLine("skip source-level check: $runtimeSource not accessible (on-device run?)")
            return
        }

        // Extract processSingle function body
        val processSingleStart = content.indexOf("processSingle")
        assertTrue(processSingleStart >= 0, "processSingle not found in source")

        // Find allocatedHeapSize and RunFinalizers after processSingle
        val allocPos = content.indexOf("allocatedHeapSize", processSingleStart)
        val runFinalizersPos = content.indexOf("RunFinalizers", processSingleStart)

        assertTrue(allocPos >= 0, "allocatedHeapSize not found in processSingle")
        assertTrue(runFinalizersPos >= 0, "RunFinalizers not found in processSingle")
        assertTrue(
            allocPos < runFinalizersPos,
            "INVARIANT VIOLATED: allocatedHeapSize (pos $allocPos) must appear " +
                "BEFORE RunFinalizers (pos $runFinalizersPos) in processSingle. " +
                "This ordering prevents the SIGSEGV @0x14 crash on OHOS restrace devices."
        )
        logLine(
            "source-level check PASS: allocatedHeapSize before RunFinalizers " +
                "(allocPos=$allocPos, runFinalizersPos=$runFinalizersPos)"
        )
    }
}
