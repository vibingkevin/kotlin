// KIND: STANDALONE_NO_TR
// EXIT_CODE: 7
// DISABLE_NATIVE: gcType=NOOP
// FREE_COMPILER_ARGS: -opt-in=kotlin.native.runtime.NativeRuntimeApi -opt-in=kotlin.experimental.ExperimentalNativeApi -Xbinary=gc=cmc -Xallocator=crt

// Under CMC, cleaner actions run on the CRT finalizer thread. exitProcess() on another thread must not
// wait for a cleaner that is still running there: here the cleaner never returns, so an exitProcess()
// that joins the finalizer thread would hang until the test times out.
// Exit code 9 means the cleaner never started, so the test did not exercise the path.

import kotlin.concurrent.AtomicInt
import kotlin.native.ref.createCleaner
import kotlin.native.runtime.GC
import kotlin.system.exitProcess

val cleanerEntered = AtomicInt(0)
val cleanerRelease = AtomicInt(0) // never set: the cleaner keeps running until the process exits

class BlockingCleanerHolder {
    val cleaner = createCleaner(1) { _ ->
        cleanerEntered.value = 1
        while (cleanerRelease.value == 0) platform.posix.usleep(1000u)
    }
}

fun armCleaner() {
    BlockingCleanerHolder()
}

fun main() {
    armCleaner()
    var attempts = 0
    while (cleanerEntered.value == 0 && attempts++ < 300) {
        GC.collect()
        platform.posix.usleep(10_000u)
    }
    if (cleanerEntered.value == 0) exitProcess(9)
    exitProcess(7)
}
