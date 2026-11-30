// KIND: STANDALONE_NO_TR
// DISABLE_NATIVE: gcType=NOOP
// FREE_COMPILER_ARGS: -opt-in=kotlin.native.runtime.NativeRuntimeApi,kotlin.experimental.ExperimentalNativeApi -Xbinary=gc=cmc -Xallocator=crt -Xbinary=verifyKotlinStack=true

/**
 * Deterministic CMC preforward reproducer for Kotlin stack roots.
 *
 * The only long-lived owner of the retained ByteArrays is the local Kotlin
 * `roots` variable.  During CMC preforward that stack slot must be rewritten
 * from the from-space Array object to its to-space copy.  If
 * KNRootsVisitor::VisitMutatorPreforwardRoots is empty, the subsequent access
 * through `roots[index]` can use the reclaimed from-space copy.
 *
 * The test intentionally uses the DFX heap setting from CRTRuntime.cpp:
 * `heapSize = 64 * KB`, which common-rt interprets as 64 MiB.  The retained
 * set is 700 * 60 KiB (~42 MiB), leaving enough room to allocate garbage while
 * forcing CMC evacuation without relying on a timing race.
 */

@file:OptIn(kotlin.experimental.ExperimentalNativeApi::class, kotlin.native.runtime.NativeRuntimeApi::class)

import kotlin.native.runtime.GC

private const val ROOT_COUNT = 700
private const val PAYLOAD_BYTES = 60 * 1024
private const val GARBAGE_ROUNDS = 4
private const val GARBAGE_COUNT = 70

private fun expected(root: Int, offset: Int): Byte =
    ((root * 31 + offset * 17) xor 0x5a).toByte()

private fun initialize(value: ByteArray, root: Int) {
    var offset = 0
    while (offset < value.size) {
        value[offset] = expected(root, offset)
        offset += 4096
    }
    value[value.lastIndex] = expected(root, value.lastIndex)
}

private fun verify(value: ByteArray, root: Int, phase: String) {
    check(value.size == PAYLOAD_BYTES) {
        "preforward $phase root[$root] size=${value.size}, expected=$PAYLOAD_BYTES"
    }
    var offset = 0
    while (offset < value.size) {
        check(value[offset] == expected(root, offset)) {
            "preforward $phase root[$root] corrupted at byte=$offset size=${value.size}"
        }
        offset += 4096
    }
    check(value[value.lastIndex] == expected(root, value.lastIndex)) {
        "preforward $phase root[$root] corrupted at final byte size=${value.size}"
    }
}

private fun verifyRoots(roots: Array<ByteArray?>, phase: String) {
    for (index in roots.indices) {
        verify(requireNotNull(roots[index]) { "preforward $phase root[$index] is null" }, index, phase)
    }
}

fun main() {
    // Deliberately keep this local live across GC.collect(): this is the root
    // category serviced by VisitMutatorPreforwardRoots, not a global/static ref.
    val roots = arrayOfNulls<ByteArray>(ROOT_COUNT)
    for (index in roots.indices) {
        roots[index] = ByteArray(PAYLOAD_BYTES).also { initialize(it, index) }
    }

    verifyRoots(roots, "before-GC")

    // Allocate short-lived arrays between retained roots.  Their evacuation
    // and reclamation creates deterministic from-space/to-space pressure while
    // the retained stack root remains reachable.
    repeat(GARBAGE_ROUNDS) { round ->
        repeat(GARBAGE_COUNT) { item ->
            ByteArray(PAYLOAD_BYTES) { ((round * GARBAGE_COUNT + item) xor it).toByte() }
        }
    }

    println("PREFORWARD-STACK-ROOTS requesting GC roots=$ROOT_COUNT payload=$PAYLOAD_BYTES")
    GC.collect()
    verifyRoots(roots, "after-GC")
    println("PREFORWARD-STACK-ROOTS PASS roots=$ROOT_COUNT")
}
