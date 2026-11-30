// KIND: STANDALONE_NO_TR
// DISABLE_NATIVE: gcType=NOOP
// FREE_COMPILER_ARGS: -opt-in=kotlin.native.SymbolNameIsInternal,kotlin.native.runtime.NativeRuntimeApi,kotlin.experimental.ExperimentalNativeApi,kotlin.native.internal.InternalForKotlinNative -Xbinary=gc=cmc -Xallocator=crt -Xbinary=verifyKotlinStack=true

/**
 * A plain `@SymbolName` import is a Kotlin-to-native boundary. It must call
 * through `Kotlin_K2NStub`, otherwise a GC requested by the native callee can
 * miss roots held by the Kotlin caller frame.
 *
 * The runtime collector takes a nullable HeapObjPtr, so `null` has the required
 * ABI shape. This intentionally uses `@SymbolName` (not `@GCUnsafeCall`) to
 * exercise the compiler's plain-SymbolName K2N-stub lowering.
 */

@file:OptIn(kotlin.experimental.ExperimentalNativeApi::class, kotlin.native.runtime.NativeRuntimeApi::class)

import kotlin.native.SymbolName

@SymbolName("Kotlin_native_internal_GC_collect")
private external fun collectThroughPlainSymbolName(heap: Any?)

private class Payload(val marker: Long, val text: String)

fun main() {
    val survivor = Payload(0x5A17L, "symbol-name-stack-root")

    // The only intended live reference to survivor while native code requests
    // CMC collection is this caller's Kotlin stack frame.
    collectThroughPlainSymbolName(null)

    check(survivor.marker == 0x5A17L)
    check(survivor.text == "symbol-name-stack-root")
    println("CRT-SYMBOL-NAME-K2N PASS")
}
