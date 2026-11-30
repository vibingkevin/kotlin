// KIND: STANDALONE_NO_TR
// DISABLE_NATIVE: gcType=NOOP
// FREE_COMPILER_ARGS: -opt-in=kotlin.native.runtime.NativeRuntimeApi,kotlin.experimental.ExperimentalNativeApi -Xbinary=gc=cmc -Xallocator=crt -Xbinary=verifyKotlinStack=true

/**
 * `processUnhandledException` invokes the user hook and that hook may reach a
 * GC safepoint. The caller's Kotlin frame therefore must be found through a
 * K2R stub while scanning roots.
 *
 * `survivor` is intentionally not captured by the hook: its only live root at
 * the collection point is the caller's stack slot. The access after the call
 * verifies that a moving CMC collection preserved and updated that root.
 */

@file:OptIn(kotlin.experimental.ExperimentalNativeApi::class, kotlin.native.runtime.NativeRuntimeApi::class)

import kotlin.native.processUnhandledException
import kotlin.native.runtime.GC
import kotlin.native.setUnhandledExceptionHook

private class Payload(val marker: Long, val text: String)

private fun makePressure(round: Int) {
    val garbage = Array(20_000) { index ->
        Payload(index.toLong(), "garbage-$round-$index")
    }
    check(garbage.last().marker == 19_999L)
}

fun main() {
    val survivor = Payload(0x13579BDFL, "processUnhandledException-stack-root")
    val exception = Error("trigger unhandled-exception hook")
    var hookCalls = 0

    setUnhandledExceptionHook { actual ->
        check(actual === exception)
        repeat(3) { round ->
            GC.collect()
            makePressure(round)
            GC.collect()
        }
        hookCalls++
    }

    processUnhandledException(exception)

    check(hookCalls == 1)
    check(survivor.marker == 0x13579BDFL)
    check(survivor.text == "processUnhandledException-stack-root")
    println("CRT-PROCESS-UNHANDLED-EXCEPTION-K2R PASS")
}
