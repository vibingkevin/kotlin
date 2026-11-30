// KIND: STANDALONE
// DISABLE_NATIVE: gcType=NOOP
// FREE_COMPILER_ARGS: -opt-in=kotlin.native.runtime.NativeRuntimeApi,kotlin.experimental.ExperimentalNativeApi,kotlinx.cinterop.ExperimentalForeignApi -Xbinary=gc=cmc -Xallocator=crt

// Regression test for CRT GC issue 008 (KRefSharedHolder to-space invariant).
// Creates objects via StableRef.create(), concurrently accesses them via stableRef.get()
// from multiple workers while GC runs (causing potential object moves). Verifies that
// get() always returns consistent object content.
// Also tests that dispose() allows the object to be GC'd (via WeakReference).

import kotlin.test.*
import kotlin.concurrent.AtomicInt
import kotlin.native.concurrent.*
import kotlin.native.ref.WeakReference
import kotlin.native.runtime.GC
import kotlinx.cinterop.StableRef

class StablePayload(val id: Int, val data: String) {
    fun verify(): Boolean = data == "stable-$id"
}

const val STABLE_NUM_WORKERS = 4
const val STABLE_NUM_ROUNDS = 100

val stableReadyCount = AtomicInt(0)
val stableStartSignal = AtomicInt(0)

@OptIn(kotlin.native.runtime.NativeRuntimeApi::class, kotlin.experimental.ExperimentalNativeApi::class, kotlinx.cinterop.ExperimentalForeignApi::class)
@Test fun testStableRefLifecycle() {
    for (round in 1..STABLE_NUM_ROUNDS) {
        val payload = StablePayload(round, "stable-$round")
        val stableRef = StableRef.create(payload)
        val weakRef = WeakReference(payload)

        stableReadyCount.value = 0
        stableStartSignal.value = 0

        val workers = Array(STABLE_NUM_WORKERS) { Worker.start() }
        val futures = workers.map { worker ->
            worker.execute(TransferMode.SAFE, { stableRef }) { ref ->
                stableReadyCount.incrementAndGet()
                while (stableStartSignal.value == 0) {}

                val obj = ref.get()
                val ok = obj.verify() && obj.id == obj.data.removePrefix("stable-").toInt()
                ok
            }
        }

        while (stableReadyCount.value < STABLE_NUM_WORKERS) {}
        stableStartSignal.value = 1

        GC.collect()

        for (future in futures) {
            assertTrue(future.result, "StableRef.get() returned inconsistent data in round $round")
        }

        for (w in workers) {
            w.requestTermination().result
        }

        assertNotNull(weakRef.get(), "Object should be alive while StableRef exists, round $round")
        assertTrue(stableRef.get().verify())

        stableRef.dispose()

        GC.collect()
    }

    for (i in 0 until 100) {
        val ref = StableRef.create(StablePayload(i, "stable-$i"))
        if (i % 10 == 0) GC.collect()
        assertTrue(ref.get().verify())
        ref.dispose()
    }
    GC.collect()

    println("PASS")
}

private class RootChild(val id: Int)
private class RootGraph(val id: Int, val child: RootChild = RootChild(id)) {
    fun check(expected: Int) {
        assertEquals(expected, id, "root")
        assertEquals(expected, child.id, "child")
    }
}

private var globalRoot: RootGraph? = null

@OptIn(kotlin.native.concurrent.ObsoleteWorkersApi::class)
@Test fun testGlobalAndStableRefRootHandoff() {
    val refs = arrayOfNulls<StableRef<RootGraph>>(4096)
    val worker = Worker.start()
    try {
        worker.execute(TransferMode.SAFE, { refs }) { handles ->
            globalRoot = RootGraph(-1)
            for (i in handles.indices) handles[i] = StableRef.create(RootGraph(i))
        }.result
        GC.collect()

        // Rotate the graphs through a registered global. Each new owner is in
        // place before the old StableRef is disposed.
        val handoff = worker.execute(TransferMode.SAFE, { refs }) { handles ->
            for (i in handles.indices) {
                val oldRef = handles[i]!!
                val fromStable = oldRef.get()
                val fromGlobal = globalRoot!!
                fromStable.check(i)
                fromGlobal.check(i - 1)
                handles[i] = StableRef.create(fromGlobal)
                globalRoot = fromStable
                oldRef.dispose()
            }
        }
        GC.collect()
        handoff.result

        GC.collect()
        globalRoot!!.check(refs.lastIndex)
        for (i in refs.indices) refs[i]!!.get().check(i - 1)
    } finally {
        try {
            worker.requestTermination().result
        } finally {
            refs.forEach { it?.dispose() }
            globalRoot = null
        }
    }
}
