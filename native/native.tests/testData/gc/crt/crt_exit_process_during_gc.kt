// KIND: STANDALONE_NO_TR
// EXIT_CODE: 7
// DISABLE_NATIVE: gcType=NOOP
// FREE_COMPILER_ARGS: -opt-in=kotlin.native.runtime.NativeRuntimeApi -opt-in=kotlin.native.concurrent.ObsoleteWorkersApi -Xbinary=gc=cmc -Xallocator=crt

// Smoke test for exitProcess() while CMC cycles are in flight: workers keep allocating and another
// worker runs GC.collect() back to back when the main thread calls exitProcess(7). Without blocking
// the GC first, std::exit() destroys common-rt objects (Taskpool, language registry) that the running
// cycle still uses, and CRT-GC-main crashes.
// This test does not reliably catch a regression: the race is rarely hit without a detector (such as
// a scribbling allocator), and when the GC thread does crash the main thread's _exit often wins, so
// the process still reports exit code 7. It checks that exitProcess() completes with the right exit
// code (no hang, no abort) while the GC is busy.

import kotlin.concurrent.AtomicInt
import kotlin.native.concurrent.*
import kotlin.native.runtime.GC
import kotlin.system.exitProcess

class ExitLeaf(val value: Long, val next: ExitLeaf?)

fun main() {
    val stop = AtomicInt(0)
    val workers = List(6) { Worker.start() }
    workers.forEach { worker ->
        worker.execute(TransferMode.SAFE, { stop }) { flag ->
            var keep: ExitLeaf? = null
            var i = 0L
            while (flag.value == 0) {
                var list: ExitLeaf? = null
                for (j in 0 until 200) list = ExitLeaf(i + j, list)
                if (i % 50L == 0L) keep = list
                i++
            }
            keep
        }
    }
    val gcWorker = Worker.start()
    gcWorker.execute(TransferMode.SAFE, { stop }) { flag ->
        while (flag.value == 0) GC.collect()
    }
    platform.posix.usleep(300_000u)
    exitProcess(7)
}
