// KIND: STANDALONE_NO_TR
// EXIT_CODE: 5
// DISABLE_NATIVE: gcType=NOOP
// FREE_COMPILER_ARGS: -opt-in=kotlin.native.runtime.NativeRuntimeApi -opt-in=kotlin.experimental.ExperimentalNativeApi -Xbinary=gc=cmc -Xallocator=crt

// Under CMC, cleaner actions run on the CRT finalizer thread. A cleaner that calls exitProcess() must
// still end the process with its exit code: exitProcess() may not try to stop the GC work by joining
// the finalizer thread, which would make that thread join itself.
// Exit code 9 means the cleaner's exitProcess(5) did not end the process: either the cleaner never ran,
// or exitProcess() failed on the finalizer thread and the main thread got to exitProcess(9).

import kotlin.native.ref.createCleaner
import kotlin.native.runtime.GC
import kotlin.system.exitProcess

class CleanerHolder {
    val cleaner = createCleaner(1) { _ -> exitProcess(5) }
}

fun armCleaner() {
    CleanerHolder()
}

fun main() {
    armCleaner()
    repeat(300) {
        GC.collect()
        platform.posix.usleep(10_000u)
    }
    exitProcess(9)
}
