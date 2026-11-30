/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 */
// WITH_PLATFORM_LIBS
// DISABLE_NATIVE: gcType=NOOP
// TARGET_BACKEND: NATIVE
// ThreadDump + LockRegistry black-box (deadlock diagnostics; one kexe for device-side run).
// Worker needs CRT (`-Xallocator=crt -Xbinary=gc=cmc`) so libcrt is linked.
// OHOS posix klib cache references libc-internal `__fortify_error` (not in the NDK sysroot).
// FREE_COMPILER_ARGS: -opt-in=kotlin.native.runtime.NativeRuntimeApi,kotlin.ExperimentalStdlibApi,kotlin.experimental.ExperimentalNativeApi,kotlinx.cinterop.ExperimentalForeignApi,kotlin.concurrent.atomics.ExperimentalAtomicApi,kotlin.native.concurrent.ObsoleteWorkersApi -Xallocator=crt -Xbinary=gc=cmc -Xbinary=lockRegistry=true
// FREE_COMPILER_ARGS: -linker-option
// FREE_COMPILER_ARGS: --defsym=__fortify_error=0

import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.incrementAndFetch
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.concurrent.TransferMode
import kotlin.native.concurrent.Worker
import kotlin.native.runtime.Debugging
import kotlin.native.runtime.GC
import kotlin.native.runtime.NativeRuntimeApi
import kotlin.native.runtime.ThreadInfo
import kotlin.test.*
import kotlin.time.TimeSource
import kotlinx.cinterop.*
import platform.posix.FILE
import platform.posix.SEEK_END
import platform.posix.close
import platform.posix.fclose
import platform.posix.fflush
import platform.posix.fileno
import platform.posix.fread
import platform.posix.fseek
import platform.posix.ftell
import platform.posix.pipe
import platform.posix.read
import platform.posix.rewind
import platform.posix.tmpfile
import platform.posix.usleep

private object OhosDeadlockDumpFixtures {
    val payload = ByteArray(8 * 1024 * 1024) { index ->
        ((index * 1_103_515_245 + 12_345) ushr 16).toByte()
    }
}

/**
 * Black-box tests for ThreadDump Kotlin APIs (deadlock diagnostics path).
 *
 * File dumps (dump*ToFile) are the assertion surface. T1–T5 map onto the
 * in-process puncture scenarios; dump exclusivity after-release is R5.
 */
@OptIn(
    ExperimentalNativeApi::class,
    ExperimentalForeignApi::class,
    NativeRuntimeApi::class,
)
class OhosThreadDumpTest {

    private val knownDomains = setOf("Kotlin", "Native", "Unknown")
    private val knownOsStates = setOf(
        "Running", "Sleeping", "DiskSleep", "Stopped", "Zombie", "Dead", "Idle", "Unknown",
    )
    private val dumpAllBudgetMs = 5_000L
    private val deepFrameMin = 16
    private val threadHeader =
        Regex("\"((?:\\\\.|[^\"])*)\" tid=(\\d+) domain=(\\S+) osState=(\\S+) frames=(\\d+)")

    private fun logLine(msg: String) = println(msg)

    private fun waitUntil(timeoutMs: Int, pred: () -> Boolean): Boolean {
        var waited = 0
        while (waited < timeoutMs) {
            if (pred()) return true
            sleepMs(10)
            waited += 10
        }
        return pred()
    }

    private fun withTmpFile(block: (file: CPointer<FILE>, fd: Int) -> Unit): String {
        val file = tmpfile()
        assertNotNull(file, "tmpfile() returned null")
        val fd = fileno(file)
        assertTrue(fd >= 0, "fileno(tmpfile()) returned $fd")
        try {
            block(file, fd)
            fflush(file)
            return readText(file)
        } finally {
            fclose(file)
        }
    }

    private fun readText(file: CPointer<FILE>): String {
        fflush(file)
        rewind(file)
        fseek(file, 0, SEEK_END)
        val size = ftell(file)
        assertTrue(size >= 0L, "dump size must be >= 0")
        if (size == 0L) return ""
        assertTrue(size <= Int.MAX_VALUE.toLong(), "dump size $size exceeds Int.MAX_VALUE")
        val sizeInt = size.toInt()
        rewind(file)
        return memScoped {
            val buf = allocArray<ByteVar>(sizeInt + 1)
            val read = fread(buf, 1u, sizeInt.toULong(), file)
            buf[read.toInt()] = 0
            buf.toKString()
        }
    }

    private data class ParsedThread(
        val name: String,
        val tid: Long,
        val domain: String,
        val osState: String,
        val frames: Int,
    )

    private fun parseThreads(dump: String): List<ParsedThread> =
        threadHeader.findAll(dump).map { m ->
            ParsedThread(
                name = m.groupValues[1],
                tid = m.groupValues[2].toLong(),
                domain = m.groupValues[3],
                osState = m.groupValues[4],
                frames = m.groupValues[5].toInt(),
            )
        }.toList()

    private fun assertThreadInfoShape(info: ThreadInfo) {
        assertTrue(info.tid > 0L, "tid must be positive, got ${info.tid}")
        assertTrue(info.domain in knownDomains, "unexpected domain=${info.domain}")
        assertTrue(info.osState in knownOsStates, "unexpected osState=${info.osState}")
    }

    @Test
    fun listThreadsPreservesNamesWithControlCharacters() {
        val name = "thread\tname"
        val worker = Worker.start(errorReporting = true, name = name)
        try {
            val thread = requireThreads().firstOrNull { it.name == name }
            assertNotNull(thread, "listThreads must preserve tabs in thread names")
        } finally {
            worker.requestTermination().result
        }
    }

    private fun requireThreads(): List<ThreadInfo> {
        val threads = Debugging.listThreads()
        assertTrue(
            threads.isNotEmpty(),
            "listThreads empty — ThreadDump is KONAN_OHOS only",
        )
        return threads
    }

    private fun startSleepingWorker(name: String): Pair<Worker, AtomicInt> {
        val entered = AtomicInt(0)
        val stop = AtomicInt(0)
        val worker = Worker.start(errorReporting = true, name = name)
        worker.execute(TransferMode.SAFE, { entered to stop }) { job ->
            job.first.store(1)
            while (job.second.load() == 0) sleepMs(50)
        }
        assertTrue(waitUntil(2_000) { entered.load() == 1 }, "worker $name did not start")
        return worker to stop
    }

    private fun stopWorker(worker: Worker, stop: AtomicInt) {
        stop.store(1)
        worker.requestTermination().result
    }

    @Test
    fun testListThreads_notEmptyAndFieldsValid() {
        val threads = requireThreads()
        threads.forEach(::assertThreadInfoShape)
        val tids = threads.map { it.tid }
        assertEquals(tids.size, tids.toSet().size, "duplicate tid in listThreads: $tids")
        logLine("T1 listThreads count=${threads.size}")
        threads.forEach { t ->
            logLine("tid=${t.tid} domain=${t.domain} osState=${t.osState} name=${t.name ?: "-"}")
        }
    }

    @Test
    fun testListThreads_namedWorkerVisible() {
        val (worker, stop) = startSleepingWorker("deadlock-list")
        try {
            sleepMs(50)
            val sleeper = Debugging.listThreads().find { it.name?.startsWith("deadlock-list") == true }
            assertNotNull(sleeper, "named worker missing from listThreads: ${Debugging.listThreads()}")
            assertThreadInfoShape(sleeper)
            assertTrue(
                sleeper.osState == "Sleeping" || sleeper.osState == "Running" || sleeper.osState == "Idle",
                "sleeper osState=${sleeper.osState}",
            )
            logLine("T1 named worker tid=${sleeper.tid} osState=${sleeper.osState} domain=${sleeper.domain}")
        } finally {
            stopWorker(worker, stop)
        }
    }

    @Test
    fun testDumpThreadStack_firstRegisteredTid() {
        val target = requireThreads().first()
        val ok = Debugging.dumpThreadStack(target.tid)
        assertTrue(ok, "dumpThreadStack tid=${target.tid} returned false")
        logLine("T2 dumpThreadStack tid=${target.tid} ok=$ok")
    }

    @Test
    fun testDumpThreadStack_tidZeroReturnsFalse() {
        assertFalse(Debugging.dumpThreadStack(0L), "tid=0 must not capture a stack")
    }

    @Test
    fun testDumpThreadStack_unknownTidReturnsFalse() {
        assertFalse(Debugging.dumpThreadStack(Long.MAX_VALUE), "unregistered tid must not capture a stack")
    }

    @Test
    fun testDumpAll_whileWorkerWaitsOnQueue() {
        val worker = Worker.start(errorReporting = true, name = "deadlock-idle")
        try {
            assertTrue(
                waitUntil(2_000) {
                    Debugging.listThreads().any { it.name?.startsWith("deadlock-idle") == true }
                },
                "idle worker missing from listThreads",
            )
            val mark = TimeSource.Monotonic.markNow()
            assertTrue(Debugging.dumpAllThreadStacks(), "dumpAll while worker waits on its queue failed")
            val elapsed = mark.elapsedNow().inWholeMilliseconds
            assertTrue(elapsed <= dumpAllBudgetMs, "idle-worker dumpAll elapsedMs=$elapsed")
            logLine("idle worker dumpAll elapsedMs=$elapsed")
        } finally {
            worker.requestTermination().result
        }
    }

    @Test
    fun testWorkerCanQueueJobsWhileCallbackIsRunning() {
        val callbackStarted = AtomicInt(0)
        val releaseCallback = AtomicInt(0)
        val jobsCompleted = AtomicInt(0)
        val enqueued = AtomicInt(0)
        val worker = Worker.start(errorReporting = true, name = "deadlock-queue")
        val enqueueWorker = Worker.start(errorReporting = true, name = "deadlock-enqueue")
        try {
            worker.execute(TransferMode.SAFE, { callbackStarted to releaseCallback }) { state ->
                state.first.store(1)
                while (state.second.load() == 0) sleepMs(10)
            }
            assertTrue(waitUntil(2_000) { callbackStarted.load() == 1 }, "worker callback did not start")

            val enqueueFuture = enqueueWorker.execute(
                TransferMode.SAFE,
                { Triple(worker, jobsCompleted, enqueued) },
            ) { state ->
                repeat(8) { value ->
                    state.first.execute(TransferMode.SAFE, { state.second to value }) { task ->
                        task.first.incrementAndFetch()
                        task.second
                    }
                }
                state.third.store(1)
            }
            val enqueuedWhileCallbackRunning = waitUntil(5_000) { enqueued.load() == 1 }

            releaseCallback.store(1)
            enqueueFuture.result
            assertTrue(enqueuedWhileCallbackRunning, "enqueue blocked while callback ran")
            assertTrue(waitUntil(5_000) { jobsCompleted.load() == 8 }, "queued jobs did not complete")
        } finally {
            releaseCallback.store(1)
            enqueueWorker.requestTermination().result
            worker.requestTermination().result
        }
    }

    @Test
    fun testDumpThreadStackToFile_hasHeaderAndFrames() {
        val target = requireThreads().first()
        val dump = withTmpFile { _, fd ->
            assertTrue(Debugging.dumpThreadStackToFile(target.tid, fd), "dumpThreadStackToFile failed")
        }
        assertTrue(dump.startsWith("# dfx-dump v2"), "missing dump header:\n$dump")
        val parsed = parseThreads(dump)
        assertEquals(1, parsed.size, "expected one thread in single dump, got $parsed")
        assertEquals(target.tid, parsed[0].tid)
        assertTrue(parsed[0].frames > 0, "expected frames>0 for tid=${target.tid}")
        logLine("T2 file dump frames=${parsed[0].frames} domain=${parsed[0].domain}")
    }

    @Test
    fun testDumpThreadStackToFile_escapesThreadName() {
        val name = "n\n\"w"
        val worker = Worker.start(errorReporting = true, name = name)
        try {
            val target = requireThreads().firstOrNull { it.name == name }
            assertNotNull(target, "named worker missing from listThreads")
            val dump = withTmpFile { _, fd ->
                assertTrue(Debugging.dumpThreadStackToFile(target.tid, fd))
            }

            assertTrue(
                dump.contains("\"n\\n\\\"w\" tid=${target.tid}"),
                "thread name must be escaped on one header line:\n$dump",
            )
            assertEquals(1, parseThreads(dump).size, "escaped name must not add a fake thread header")
        } finally {
            worker.requestTermination().result
        }
    }

    @Test
    fun testDumpAllThreadStacks_completesWithinBudget() {
        val listed = requireThreads()
        val mark = TimeSource.Monotonic.markNow()
        val ok = Debugging.dumpAllThreadStacks()
        val elapsed = mark.elapsedNow().inWholeMilliseconds
        assertTrue(ok, "dumpAllThreadStacks returned false")
        assertTrue(
            elapsed <= dumpAllBudgetMs,
            "R7 dumpAll elapsedMs=$elapsed exceeds $dumpAllBudgetMs (listed=${listed.size})",
        )
        logLine("T3 dumpAll ok=$ok listed=${listed.size} elapsedMs=$elapsed")
    }

    @Test
    fun testDumpAllThreadStacksToFile_matchesListAndEndMarker() {
        val listed = requireThreads()
        val dump = withTmpFile { _, fd ->
            assertTrue(Debugging.dumpAllThreadStacksToFile(fd), "dumpAllThreadStacksToFile failed")
        }
        assertTrue(dump.startsWith("# dfx-dump v2"), "missing dump header")
        assertTrue(
            dump.contains("[ThreadDump] end count=${listed.size}"),
            "missing end marker for count=${listed.size}:\n$dump",
        )
        val parsed = parseThreads(dump)
        assertEquals(listed.size, parsed.size, "file threads=${parsed.size} listThreads=${listed.size}")
        parsed.forEach { t ->
            assertTrue(t.tid > 0L, "parsed tid=$t")
            assertTrue(t.domain in knownDomains, "parsed domain=${t.domain}")
            assertTrue(t.osState in knownOsStates, "parsed osState=${t.osState}")
        }
        assertTrue(parsed.any { it.frames > 0 }, "dumpAll produced only empty stacks")
        logLine("T3 file dump threads=${parsed.size} withFrames=${parsed.count { it.frames > 0 }}")
    }

    @Test
    fun testDumpAll_whileNamedWorkerSleeps() {
        val (worker, stop) = startSleepingWorker("deadlock-sleep")
        try {
            sleepMs(50)
            val listed = Debugging.listThreads()
            val sleeper = listed.find { it.name?.startsWith("deadlock-sleep") == true }
            assertNotNull(sleeper, "deadlock-sleep missing: $listed")
            val dump = withTmpFile { _, fd ->
                assertTrue(Debugging.dumpAllThreadStacksToFile(fd))
            }
            val parsed = parseThreads(dump)
            val dumped = parsed.find { it.name.startsWith("deadlock-sleep") }
            assertNotNull(dumped, "sleeper missing from dump file:\n$dump")
            assertEquals(sleeper.tid, dumped.tid)
            assertTrue(dumped.frames > 0, "sleeper frames=0 tid=${dumped.tid}")
            logLine("T4 sleeper tid=${dumped.tid} frames=${dumped.frames} osState=${dumped.osState}")
        } finally {
            stopWorker(worker, stop)
        }
    }

    @Test
    fun testDumpThreadStack_deepWorkerHasAtLeast16Frames() {
        val entered = AtomicInt(0)
        val stop = AtomicInt(0)
        val worker = Worker.start(errorReporting = true, name = "deadlock-deep")
        try {
            worker.execute(TransferMode.SAFE, { entered to stop }) { p ->
                p.first.store(1)
                deepRecurseAndBlock(24, p.second)
            }
            assertTrue(waitUntil(2_000) { entered.load() == 1 }, "deep worker did not start")
            sleepMs(300)
            val target = Debugging.listThreads().find { it.name?.startsWith("deadlock-deep") == true }
            assertNotNull(target, "deadlock-deep missing from listThreads")
            val dump = withTmpFile { _, fd ->
                assertTrue(
                    Debugging.dumpThreadStackToFile(target.tid, fd),
                    "dumpThreadStackToFile deep tid=${target.tid} failed",
                )
            }
            val parsed = parseThreads(dump).single()
            assertTrue(
                parsed.frames >= deepFrameMin,
                "R6 expected frames>=$deepFrameMin, got ${parsed.frames} tid=${parsed.tid}\n$dump",
            )
            logLine("T5 deep tid=${parsed.tid} frames=${parsed.frames}")
        } finally {
            stop.store(1)
            worker.requestTermination().result
        }
    }

    @Test
    fun testDumpMemorySucceedsAfterDumpAllReleasesExclusive() {
        val listed = requireThreads()
        assertTrue(Debugging.dumpAllThreadStacks(), "dumpAllThreadStacks failed")
        val dumpOk = withTmpFile { _, fd ->
            assertTrue(
                Debugging.dumpMemory(fd.toLong()),
                "dumpMemory after dumpAll must succeed (exclusive gate released); listed=${listed.size}",
            )
        }
        assertTrue(dumpOk.startsWith("Kotlin/Native dump") || dumpOk.isNotEmpty(), "kdump empty")
        logLine("Case5 dumpMemory after dumpAll ok size=${dumpOk.length}")
    }

    @Test
    fun testThreadDiagnosticsRemainAvailableDuringAsyncMemoryDump() {
        assertEquals(8 * 1024 * 1024, OhosDeadlockDumpFixtures.payload.size)
        GC.collect()
        val pipeDescriptors = memScoped {
            val descriptors = allocArray<IntVar>(2)
            assertEquals(0, pipe(descriptors), "pipe() failed")
            descriptors[0] to descriptors[1]
        }
        val readFd = pipeDescriptors.first
        val writeFd = pipeDescriptors.second
        var writeFdOpen = true
        var readFdOpen = true
        var sleepingWorker: Pair<Worker, AtomicInt>? = null
        var diagnosticWorker: Worker? = null
        try {
            sleepingWorker = startSleepingWorker("deadlock-kdump")
            diagnosticWorker = Worker.start(errorReporting = true, name = "deadlock-diagnostic")
            val target = Debugging.listThreads().firstOrNull {
                it.name?.startsWith("deadlock-kdump") == true
            }
            assertNotNull(target, "named worker missing before memory dump")
            assertTrue(Debugging.dumpMemoryAsync(writeFd.toLong(), false), "asynchronous memory dump failed")
            assertEquals(0, close(writeFd), "close parent dump pipe writer")
            writeFdOpen = false
            val initialBytesRead = memScoped {
                val buffer = allocArray<ByteVar>(16 * 1024)
                var total = 0L
                while (total < 64 * 1024) {
                    val count = read(readFd, buffer, 16_384uL)
                    if (count == 0L) break
                    assertTrue(count > 0L, "read from dump pipe failed")
                    total += count
                }
                total
            }
            assertTrue(initialBytesRead >= 64 * 1024, "dump ended before producing enough data")
            // Leave the rest unread; the large payload keeps the child writer active.
            val activeDiagnosticWorker = diagnosticWorker ?: error("diagnostic worker was not started")
            val diagnostic = activeDiagnosticWorker.execute(TransferMode.SAFE, { target.tid }) { tid ->
                val threads = Debugging.listThreads()
                threads.any { it.tid == tid } && Debugging.dumpThreadStack(tid)
            }
            assertTrue(diagnostic.result, "thread list and stack capture failed during memory dump")

            val bytesRead = memScoped {
                val buffer = allocArray<ByteVar>(16 * 1024)
                var total = initialBytesRead
                while (true) {
                    val count = read(readFd, buffer, 16_384uL)
                    if (count == 0L) break
                    assertTrue(count > 0L, "read from dump pipe failed")
                    total += count
                }
                total
            }
            assertTrue(bytesRead > 0L, "asynchronous memory dump produced no output")
        } finally {
            if (writeFdOpen) close(writeFd)
            if (readFdOpen) close(readFd)
            diagnosticWorker?.requestTermination()?.result
            sleepingWorker?.let { (worker, stop) -> stopWorker(worker, stop) }
        }
    }

    @Test
    fun testSequentialDumpAllDoesNotStickExclusive() {
        repeat(2) { i ->
            assertTrue(Debugging.dumpAllThreadStacks(), "dumpAll #$i failed")
        }
        logLine("sequential dumpAll ok")
    }
}

/**
 * LockRegistry through synchronized lazy (`Lock` is internal).
 * The kexe is built with -Xbinary=lockRegistry=true, so these cases run with the
 * registry armed. Synthetic lock cycles and pthread mutex contention are asserted
 * in LockRegistryTest.cpp; these cases cover lazy behavior and Worker contention.
 */
@OptIn(
    ExperimentalNativeApi::class,
    ExperimentalForeignApi::class,
)
class OhosLockRegistryTest {

    private fun logLine(msg: String) = println(msg)

    private fun waitUntil(timeoutMs: Int, pred: () -> Boolean): Boolean {
        var waited = 0
        while (waited < timeoutMs) {
            if (pred()) return true
            sleepMs(10)
            waited += 10
        }
        return pred()
    }

    @Test
    fun testSynchronizedLazy_sameThreadReenter() {
        val depth = AtomicInt(0)
        lateinit var lazyV: Lazy<Int>
        lazyV = lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            val d = depth.incrementAndFetch()
            if (d == 1) {
                lazyV.value
            } else {
                42
            }
        }
        val v = lazyV.value
        assertEquals(42, v)
        assertEquals(2, depth.load())
        logLine("Case2 reenter ok value=$v depth=${depth.load()}")
    }

    @Test
    fun testSynchronizedLazy_idempotentAfterInit() {
        val runs = AtomicInt(0)
        val lazyV = lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            runs.incrementAndFetch()
            7
        }
        assertEquals(7, lazyV.value)
        assertEquals(7, lazyV.value)
        assertEquals(1, runs.load())
    }

    @Test
    fun testSynchronizedLazy_multiWorkerContentionCompletes() {
        val started = AtomicInt(0)
        val finished = AtomicInt(0)
        val workerCount = 4
        val lazyValue = lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
            sleepMs(200)
            42
        }
        val workers = List(workerCount) { idx ->
            Worker.start(errorReporting = true, name = "deadlock-lz$idx")
        }
        try {
            workers.forEach { w ->
                w.execute(
                    TransferMode.SAFE,
                    { ContendJob(started, finished, workerCount, lazyValue) },
                ) { job ->
                    job.started.incrementAndFetch()
                    while (job.started.load() < job.total) {
                        sleepMs(1)
                    }
                    val v = job.lazyValue.value
                    if (v != 42) error("lazy value=$v")
                    job.finished.incrementAndFetch()
                }
            }
            assertTrue(
                waitUntil(5_000) { finished.load() == workerCount },
                "lazy contention stuck: finished=${finished.load()}/$workerCount started=${started.load()}",
            )
            logLine("Case3 contention ok workers=$workerCount value=42")
        } finally {
            workers.forEach { it.requestTermination().result }
        }
    }
}

private data class ContendJob(
    val started: AtomicInt,
    val finished: AtomicInt,
    val total: Int,
    val lazyValue: Lazy<Int>,
)

private fun sleepMs(ms: Int) {
    if (ms <= 0) return
    usleep((ms * 1000).toUInt())
}

private fun deepRecurseAndBlock(depth: Int, stop: AtomicInt): Int {
    if (depth <= 0) {
        while (stop.load() == 0) {
            usleep(50_000u)
        }
        return 0
    }
    return deepRecurseAndBlock(depth - 1, stop) + 1
}
