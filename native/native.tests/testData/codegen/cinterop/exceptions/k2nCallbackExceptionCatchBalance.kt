// IGNORE_KLIB_BACKEND_ERRORS_WITH_CUSTOM_SECOND_STAGE: Native:2.3
// ^^^ KT-79742 is fixed in 2.3.20-Beta1

// Regression test for the precise-stack K2N call adapter (exceptionHandlerForK2NCall):
// a Kotlin exception thrown from a C callback and crossing back into Kotlin
// (Kotlin -> C -> Kotlin throw -> unwind through C -> Kotlin catch) must leave the
// libc++abi catch state balanced.
//
// Before the fix the adapter forwarded the exception with __cxa_begin_catch +
// __cxa_rethrow and nothing repaid the begin_catch, so every crossing left one entry
// on the thread's caughtExceptions stack: __cxa_current_exception_type() stayed
// non-null, the ExceptionObjHolder was never destroyed and its GC root kept the
// exception (and everything reachable from it) alive across any number of GCs.
//
// The adapter is only emitted with precise stackmaps (ohos_arm64); on other targets
// this test checks that the same Kotlin-level behaviour holds.

// TARGET_BACKEND: NATIVE
// MODULE: cinterop
// FILE: k2nCatchBalance.def
language = C
---
void runCallback(void(*callback)(void));
_Bool hasCaughtCxxException(void);

// FILE: k2nCatchBalance.cpp
#include <cxxabi.h>

extern "C" void runCallback(void(*callback)(void)) {
    callback();
}

extern "C" bool hasCaughtCxxException() {
    // Non-null while caughtExceptions is non-empty, i.e. while some catch is still open.
    return abi::__cxa_current_exception_type() != nullptr;
}

// MODULE: main(cinterop)
// FILE: main.kt
@file:OptIn(
    kotlinx.cinterop.ExperimentalForeignApi::class,
    kotlin.experimental.ExperimentalNativeApi::class,
    kotlin.native.runtime.NativeRuntimeApi::class,
)

import k2nCatchBalance.*
import kotlin.native.ref.WeakReference
import kotlin.native.runtime.GC
import kotlinx.cinterop.staticCFunction

private const val CROSSINGS = 16

class Payload(val bytes: ByteArray)

class CallbackException(val payload: Payload) : Exception()

private val weakPayloads = mutableListOf<WeakReference<Payload>>()

fun throwFromCallback() {
    val payload = Payload(ByteArray(1024))
    weakPayloads.add(WeakReference(payload))
    throw CallbackException(payload)
}

// Kept in a separate function so that no exception reference stays live in box()'s frame.
fun crossBoundary(): String? {
    repeat(CROSSINGS) {
        try {
            runCallback(staticCFunction(::throwFromCallback))
            return "FAIL: no exception was thrown from the callback"
        } catch (e: CallbackException) {
            // Expected: the Kotlin exception crossed the C frame and was caught here.
        }
    }
    return null
}

fun box(): String {
    crossBoundary()?.let { return it }

    if (hasCaughtCxxException()) {
        return "FAIL: C++ catch state is not clean after $CROSSINGS K2N exception crossings"
    }

    repeat(5) { GC.collect() }

    val alive = weakPayloads.count { it.value != null }
    if (alive != 0) {
        return "FAIL: $alive of $CROSSINGS exception payloads are still reachable after GC"
    }
    return "OK"
}
