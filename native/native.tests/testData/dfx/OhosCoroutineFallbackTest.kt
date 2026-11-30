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
// TARGET_BACKEND: NATIVE
// FREE_COMPILER_ARGS: -opt-in=kotlin.ExperimentalStdlibApi,kotlin.experimental.ExperimentalNativeApi,kotlinx.cinterop.ExperimentalForeignApi,kotlin.native.internal.InternalForKotlinNative

@file:OptIn(ExperimentalForeignApi::class, kotlin.native.runtime.NativeRuntimeApi::class)

package dfx

import kotlin.coroutines.*
import kotlin.native.internal.GCUnsafeCall
import kotlin.native.runtime.GC
import kotlinx.cinterop.*
import kotlin.test.*

/** Runs without SDK resolvers so state-machine addresses cannot masquerade as stable Job ids. */
class OhosCoroutineFallbackTest {
    private suspend fun waitAtSite(capture: (Continuation<Unit>) -> Unit) {
        suspendCoroutine<Unit> { capture(it) }
    }

    private fun tree(): String = memScoped {
        val capacity = 8192
        val buffer = allocArray<ByteVar>(capacity)
        assertTrue(fallbackTree(buffer, capacity.toULong()))
        buffer.toKString()
    }

    @Test
    fun testFallbackIdentitySurvivesCollectionAndMultipleFrames() {
        fallbackDisable()
        fallbackEnable()
        var next: Continuation<Unit>? = null
        var completed = false
        val body: suspend () -> Unit = {
            waitAtSite { next = it }
            waitAtSite { next = it }
        }
        val completion = object : Continuation<Unit> {
            override val context: CoroutineContext = EmptyCoroutineContext
            override fun resumeWith(result: Result<Unit>) {
                result.getOrThrow()
                completed = true
            }
        }
        body.startCoroutine(completion)
        val first = tree()
        assertTrue(first.contains("\"state\":\"SUSPENDED\""))
        assertTrue(first.contains("\"liveJobCount\":1"))
        val id = first.substringAfter("\"id\":").substringBefore(',')
        assertTrue(id.toLong() < 0, "fallback identity must be synthetic, not a heap address")
        GC.collect()
        assertNotNull(next).resume(Unit)
        val second = tree()
        assertTrue(second.contains("\"id\":$id,"), "the same id survives another state machine")
        assertTrue(second.contains("\"state\":\"SUSPENDED\""))
        assertTrue(second.contains("\"liveJobCount\":1"))
        assertFalse(completed)
        GC.collect()
        assertNotNull(next).resume(Unit)
        assertTrue(completed)
        assertTrue(tree().contains("\"jobs\":[]"))
        fallbackDisable()
        fallbackEnable()
        body.startCoroutine(completion)
        val replacementId = tree().substringAfter("\"id\":").substringBefore(',')
        assertNotEquals(id, replacementId, "new lifetimes must not reuse an id across collection sessions")
        assertNotNull(next).resume(Unit)
        assertNotNull(next).resume(Unit)
        assertTrue(tree().contains("\"jobs\":[]"))
    }

    @Test
    fun testDisabledCreationDoesNotBecomeRegisteredAfterEnable() {
        fallbackDisable()
        var next: Continuation<Unit>? = null
        val body: suspend () -> Unit = { waitAtSite { next = it } }
        body.startCoroutine(object : Continuation<Unit> {
            override val context: CoroutineContext = EmptyCoroutineContext
            override fun resumeWith(result: Result<Unit>) = result.getOrThrow()
        })
        fallbackEnable()
        assertNotNull(next).resume(Unit)
        assertTrue(tree().contains("\"jobs\":[]"))
    }
}

@GCUnsafeCall("_ZN3dfx27RuntimeDfxOnCoroutineEnableEv")
private external fun fallbackEnable()

@GCUnsafeCall("_ZN3dfx28RuntimeDfxOnCoroutineDisableEv")
private external fun fallbackDisable()

@GCUnsafeCall("_ZN3dfx24RuntimeDfxGetJobTreeJsonEPcm")
private external fun fallbackTree(buffer: CPointer<ByteVar>, capacity: ULong): Boolean
