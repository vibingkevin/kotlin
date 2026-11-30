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
// Active Job tree, terminal removal, completion observers, suspend sites and bounded FIFO eviction.
// FREE_COMPILER_ARGS: -opt-in=kotlin.ExperimentalStdlibApi,kotlin.experimental.ExperimentalNativeApi,kotlinx.cinterop.ExperimentalForeignApi,kotlin.native.internal.InternalForKotlinNative,kotlin.native.runtime.NativeRuntimeApi

@file:OptIn(ExperimentalForeignApi::class)

package dfx

import kotlin.concurrent.atomics.AtomicInt
import kotlin.native.concurrent.Worker
import kotlin.native.concurrent.TransferMode
import kotlin.native.concurrent.Future
import kotlin.coroutines.*
import kotlin.coroutines.intrinsics.*
import kotlin.native.runtime.CoroutineAnalysis
import kotlin.native.internal.GCUnsafeCall
import kotlin.native.runtime.NativeRuntimeApi
import kotlinx.cinterop.*
import kotlin.test.*
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import platform.posix.usleep

/** Black-box tests using the production probes and the always-linked dfx_api module. */
@OptIn(ExperimentalForeignApi::class, NativeRuntimeApi::class)
class OhosCoroutineRegistryTest {

    @Test
    fun testDirectStartPreservesCompletionContract() {
        installTestResolvers()
        freshSession()
        val completion = RecordingCompletion<Unit>(TestJob(981L, 0L, "direct"))
        val sync: suspend () -> Unit = {}
        assertEquals(Unit, sync.startCoroutineUninterceptedOrReturn(completion))
        assertNull(completion.result)
        assertFalse(isJobPublished(981L))

        val failure = IllegalStateException("direct failure")
        val throwing: suspend () -> Unit = { throw failure }
        assertSame(failure, assertFailsWith<IllegalStateException> {
            throwing.startCoroutineUninterceptedOrReturn(completion)
        })
        assertNull(completion.result)
        assertFalse(isJobPublished(981L))

        var next: Continuation<Unit>? = null
        val async: suspend () -> Unit = {
            suspendCoroutine<Unit> { next = it }
        }
        assertSame(COROUTINE_SUSPENDED, async.startCoroutineUninterceptedOrReturn(completion))
        assertEquals("SUSPENDED", stringAfter(jobJson(981L), "state"))
        assertNull(completion.result)
        assertNotNull(next).resume(Unit)
        assertNotNull(completion.result).getOrThrow()
        assertFalse(isJobPublished(981L))
    }

    @Test
    fun testDeclinedObserverDoesNotSuppressDuplicateBodyCleanup() {
        installTestResolvers()
        freshSession()
        var attempts = 0
        CoroutineAnalysis.installJobCompletionRegistrar { _, _ ->
            attempts++
            false
        }
        try {
            val job = TestJob(982L, 0L, "duplicate")
            val body: suspend () -> Unit = {}
            body.createCoroutine(RecordingCompletion<Unit>(job))
            body.startCoroutine(RecordingCompletion<Unit>(job))
            assertEquals(1, attempts)
            assertFalse(isJobPublished(982L))

            val pending = TestJob(983L, 0L, "pending")
            CoroutineAnalysis.installJobCompletionRegistrar { _, _ ->
                body.startCoroutine(RecordingCompletion<Unit>(pending))
                assertTrue(isJobPublished(983L))
                false
            }
            body.createCoroutine(RecordingCompletion<Unit>(pending))
            assertFalse(isJobPublished(983L))
        } finally {
            installTestResolvers()
        }
    }

    private fun logLine(message: String) = println(message)

    /** CoroutineRegistry::maxActive bounds active Job records. */
    private val tableCapacity = 1024

    /** Mirrors CoroutineRegistry::StateName for live Jobs. */
    private val liveStates = setOf("CREATED", "RUNNING", "SUSPENDED")

    /**
     * The application-supplied Job identity/resolver inputs (kotlinx `Job` + `CoroutineName` in a
     * real app; here a context element). `dfxlogging` installs the same resolver hooks for kotlinx.
     */
    private class TestJob(
        val id: Long,
        val parentId: Long,
        val name: String,
        val observeCompletion: Boolean = false,
    ) :
        AbstractCoroutineContextElement(TestJob) {
        companion object Key : CoroutineContext.Key<TestJob>

        var onCompletion: ((Throwable?) -> Unit)? = null
        var completed = false

        fun complete(cause: Throwable? = null) {
            completed = true
            val callback = onCompletion
            onCompletion = null
            callback?.invoke(cause)
        }
    }

    private class RecordingCompletion<T>(override val context: CoroutineContext) : Continuation<T> {
        var result: Result<T>? = null

        override fun resumeWith(result: Result<T>) {
            this.result = result
        }
    }

    private fun installTestResolvers() {
        CoroutineAnalysis.installJobIdResolver { context -> context[TestJob]?.id }
        CoroutineAnalysis.installJobParentResolver { context -> context[TestJob]?.parentId }
        CoroutineAnalysis.installJobNameResolver { context -> context[TestJob]?.name }
        CoroutineAnalysis.installJobCompletionRegistrar { context, onCompletion ->
            val job = context[TestJob]
            if (job == null || !job.observeCompletion) {
                false
            } else {
                if (job.completed) onCompletion(null) else job.onCompletion = onCompletion
                true
            }
        }
    }

    /** Disable then enable: the enabled transition starts a fresh diagnosis session (table cleared). */
    private fun freshSession() {
        dfxCoroutineDisable()
        dfxCoroutineEnable()
        assertTrue(dfxIsCoroutineEnabled(), "KMPCoroutine.enable must arm the registry before its events")
    }

    private fun jobTreeJson(): String {
        val bufferSize = 512 * 1024
        val buffer = nativeHeap.allocArray<ByteVar>(bufferSize)
        try {
            assertTrue(dfxGetJobTreeJson(buffer, bufferSize.toULong()), "getJobTreeJson must fit a 512 KiB buffer")
            return buffer.toKString()
        } finally {
            nativeHeap.free(buffer)
        }
    }

    private fun jobJson(jobId: Long): String = memScoped {
        val bufferSize = 8 * 1024
        val buffer = allocArray<ByteVar>(bufferSize)
        assertTrue(dfxGetJobJson(buffer, bufferSize.toULong(), jobId))
        buffer.toKString()
    }

    private fun isJobPublished(jobId: Long): Boolean = jobTreeJson().contains("\"id\":$jobId,")

    private fun longAfter(json: String, key: String): Long? {
        val marker = "\"$key\":"
        val index = json.indexOf(marker)
        if (index < 0) return null
        var end = index + marker.length
        val start = end
        while (end < json.length && (json[end] == '-' || json[end].isDigit())) ++end
        return json.substring(start, end).toLongOrNull()
    }

    private fun stringAfter(json: String, key: String): String? {
        val marker = "\"$key\":\""
        val index = json.indexOf(marker)
        if (index < 0) return null
        val start = index + marker.length
        val end = json.indexOf('"', start)
        return if (end < 0) null else json.substring(start, end)
    }

    @Test
    fun testRealSuspensionPublishesUserSiteAndName() {
        installTestResolvers()
        freshSession()
        var suspendPoint: Continuation<String>? = null
        val completion = RecordingCompletion<String>(EmptyCoroutineContext + TestJob(42L, 7L, "worker"))
        val body: suspend () -> String = suspend {
            suspendCoroutine<String> { continuation -> suspendPoint = continuation }
        }
        body.startCoroutine(completion)
        assertNotNull(suspendPoint, "startCoroutine must run until suspendCoroutine suspends")

        val tree = jobTreeJson()
        logLine("suspended tree=$tree")
        assertEquals(42L, longAfter(tree, "id"), "the resolver-provided Job id is the node id")
        assertEquals("worker", stringAfter(tree, "name"), "CoroutineName is published next to the id")
        assertEquals("SUSPENDED", stringAfter(tree, "state"))
        // `suspendCoroutine` is an inline helper, so the recorded site can point at the helper's
        // own source unit (stdlib `Coroutines.kt`) instead of this file. What the panel relies on is
        // a resolved file:line pair, and that a library-internal fallback never replaces it.
        val suspendedFile = stringAfter(tree, "suspendedFile")
        assertNotNull(suspendedFile, "a SUSPENDED Job must carry a suspend site")
        assertTrue(suspendedFile.endsWith(".kt"), "suspend site must be a source file, got '$suspendedFile'")
        assertTrue((longAfter(tree, "suspendedLine") ?: -1L) > 0L, "suspendedLine must point at the suspend call")
        assertFalse(tree.contains("\"suspendedSiteFromLibrary\":true"), "a user-code site is not a library fallback")
        assertNull(longAfter(tree, "parentId"), "an unregistered parent (Scope / SupervisorJob) is reported as a root")
        assertEquals(7L, longAfter(tree, "orphanParentId"), "the dropped edge stays visible as orphanParentId")
        assertEquals(1L, longAfter(tree, "unresolvedParentEdges"))
        assertNull(longAfter(jobJson(42L), "parentId"), "single-node queries use the same resolved parent edge")
        assertEquals(7L, longAfter(jobJson(42L), "orphanParentId"))
        assertEquals(tableCapacity.toLong(), longAfter(tree, "maxActiveJobs"))
        val state = stringAfter(tree, "state")
        assertNotNull(state)
        assertTrue(state in liveStates, "the suspended Job has a live state")

        suspendPoint.resume("done")
        assertEquals("done", completion.result?.getOrNull())

        val after = jobTreeJson()
        logLine("after resume tree=$after")
        assertEquals(0L, longAfter(after, "liveJobCount"), "a finished Job is no longer live")
        assertFalse(isJobPublished(42L), "the completed Job is removed immediately")
        assertEquals("{\"job\":null}", jobJson(42L))
        assertTrue((longAfter(after, "terminatedJobCount") ?: 0L) >= 1L)
        logLine("real suspend/resume: SUSPENDED with user site -> live=0")
    }

    @Test
    fun testCompletedParentIsRemovedAndChildBecomesRoot() {
        freshSession()
        dfxOnJobCreated(11L, 100L, 0L)
        dfxOnJobCreated(12L, 200L, 100L)
        dfxOnJobSuspended(12L, 200L, "api/FetchHomeData.kt", 47, 0)

        var tree = jobTreeJson()
        assertTrue(
            tree.contains("\"id\":200,\"parentId\":100"),
            "a parent inside the frame keeps its hierarchical edge",
        )
        assertEquals(0L, longAfter(tree, "unresolvedParentEdges"))

        dfxOnJobCompleted(11L, 100L)
        tree = jobTreeJson()
        assertEquals(1L, longAfter(tree, "liveJobCount"), "only the child remains live")
        assertTrue(tree.contains("\"id\":200,\"parentId\":null"), "the child becomes a root")
        assertFalse(isJobPublished(100L))
        assertTrue(isJobPublished(200L))
        assertFalse(tree.contains("\"state\":\"COMPLETED\""))
        assertEquals(0L, longAfter(tree, "evictedJobCount"))
    }

    @Test
    fun testLibrarySuspendSiteDoesNotOverwriteUserSite() {
        freshSession()
        dfxOnJobCreated(21L, 300L, 0L)
        dfxOnJobSuspended(21L, 300L, "UserCode.kt", 10, 0)
        dfxOnJobSuspended(21L, 300L, "JobSupport.kt", 1334, 1)

        val tree = jobTreeJson()
        assertEquals(
            "UserCode.kt", stringAfter(tree, "suspendedFile"),
            "a library-internal frame must not replace the user site",
        )
        assertEquals(10L, longAfter(tree, "suspendedLine"))
        assertFalse(tree.contains("\"suspendedSiteFromLibrary\":true"))
        logLine("library fallback did not overwrite user site")
    }

    @Test
    fun testNamedJobCarriesCoroutineName() {
        freshSession()
        dfxOnJobCreated(71L, 800L, 0L)
        dfxOnJobNamed(71L, 800L, "biz-refresh")
        val tree = jobTreeJson()
        assertEquals("biz-refresh", stringAfter(tree, "name"), "the panel shows the CoroutineName instead of the id")
        logLine("named job publishes name=biz-refresh")
    }

    @Test
    fun testResumeClearsSuspendSiteAndReportsRunning() {
        freshSession()
        dfxOnJobCreated(31L, 400L, 0L)
        dfxOnJobSuspended(31L, 400L, "User.kt", 12, 0)
        dfxOnJobResumed(31L, 400L)

        val tree = jobTreeJson()
        assertEquals("RUNNING", stringAfter(tree, "state"))
        assertEquals("", stringAfter(tree, "suspendedFile"), "a resumed Job has no suspend site")
        assertEquals(-1L, longAfter(tree, "suspendedLine"))
        logLine("resume clears the suspend site")
    }

    @Test
    fun testTableCapacityConstant() {
        assertEquals(tableCapacity.toULong(), dfxCoroutineTableCapacity())
        logLine("table capacity=${dfxCoroutineTableCapacity()}")
    }

    @Test
    fun testFullTableEvictsOldestUnfinishedRecord() {
        freshSession()
        dfxOnJobCreated(1000L, 1000L, 0L) // parent
        dfxOnJobCreated(1001L, 1001L, 1000L) // child of the oldest record
        for (id in 1002L..2023L) dfxOnJobCreated(id, id, 0L)
        assertEquals(tableCapacity.toLong(), longAfter(jobTreeJson(), "liveJobCount"))

        dfxOnJobCreated(9999L, 9999L, 0L) // over capacity by one

        val tree = jobTreeJson()
        assertEquals(tableCapacity.toLong(), longAfter(tree, "liveJobCount"), "the table still holds 1024 live Jobs")
        assertEquals(1L, longAfter(tree, "evictedJobCount"))
        assertTrue(tree.contains("\"registryOverflow\":true"), "an evicted tree must be reported as incomplete")
        assertTrue(tree.contains("\"complete\":false"))
        assertTrue(tree.contains("\"warnings\":[{\"code\":30005"))
        assertTrue(tree.contains("\"source\":\"coroutine-table\""))
        assertFalse(tree.contains("\"expected\":"), "the expected live count cannot be reconstructed")
        assertFalse(isJobPublished(1000L), "the earliest unfinished record is released")
        assertTrue(isJobPublished(1001L), "remaining records stay readable")
        assertTrue(tree.contains("\"id\":1001,\"parentId\":null"), "children of a released parent become roots")
        assertTrue(isJobPublished(9999L))
        logLine("evicted=1: oldest unfinished record released, live tree remains readable")
    }

    @Test
    fun testCompletionReleasesCapacityWithoutEviction() {
        freshSession()
        for (id in 1000L..2023L) dfxOnJobCreated(id, id, 0L)
        dfxOnJobCompleted(1900L, 1900L)
        dfxOnJobCompleted(1500L, 1500L)
        assertFalse(isJobPublished(1900L))
        assertFalse(isJobPublished(1500L))
        dfxOnJobCreated(9999L, 9999L, 0L)
        dfxOnJobCreated(10000L, 10000L, 0L)
        var tree = jobTreeJson()
        assertEquals(0L, longAfter(tree, "evictedJobCount"))
        assertEquals(2L, longAfter(tree, "terminatedJobCount"))
        assertEquals(tableCapacity.toLong(), longAfter(tree, "liveJobCount"))
        assertFalse(tree.contains("\"registryOverflow\":true"))
        assertTrue(isJobPublished(1000L))

        dfxOnJobCreated(10001L, 10001L, 0L)
        tree = jobTreeJson()
        assertEquals(1L, longAfter(tree, "evictedJobCount"))
        assertFalse(isJobPublished(1000L))
        assertTrue(tree.contains("\"registryOverflow\":true"))
    }

    @Test
    fun testStateChangesAndDuplicateCreationDoNotChangeEvictionOrder() {
        freshSession()
        for (id in 1000L..2023L) dfxOnJobCreated(id, id, 0L)
        dfxOnJobSuspended(1000L, 1000L, "Oldest.kt", 42, 0)
        dfxOnJobCreated(9000L, 1000L, 0L) // duplicate must not move the oldest registration
        dfxOnJobResumed(1001L, 1001L)
        dfxOnJobCreated(9999L, 9999L, 0L)
        assertFalse(isJobPublished(1000L), "SUSPENDED still follows original registration order")
        dfxOnJobCreated(10000L, 10000L, 0L)
        assertFalse(isJobPublished(1001L), "RUNNING has no priority over older unfinished Jobs")
        dfxOnJobCreated(10001L, 10001L, 0L)
        assertFalse(isJobPublished(1002L), "CREATED follows the same FIFO")
        val tree = jobTreeJson()
        assertEquals(3L, longAfter(tree, "evictedJobCount"))
        assertEquals(tableCapacity.toLong(), longAfter(tree, "liveJobCount"))
    }

    @Test
    fun testNestedCoroutineStartedFromAFrameIsNotRegisteredAsAJob() {
        installTestResolvers()
        freshSession()
        val completion = RecordingCompletion<Unit>(EmptyCoroutineContext + TestJob(91L, 0L, "outer"))
        var frame: Continuation<Unit>? = null
        val outer: suspend () -> Unit = {
            suspendCoroutineUninterceptedOrReturn<Unit> { continuation ->
                frame = continuation
                COROUTINE_SUSPENDED
            }
        }
        outer.startCoroutine(completion)
        assertNotNull(frame, "the outer coroutine must capture its own frame")
        assertEquals(1L, longAfter(jobTreeJson(), "createdJobCount"), "the outer Job is registered")

        val nested: suspend () -> Unit = { }
        nested.startCoroutineUninterceptedOrReturn(frame)

        val tree = jobTreeJson()
        assertEquals(1L, longAfter(tree, "createdJobCount"), "a nested lambda is not a second Job")
        assertEquals(0L, longAfter(tree, "duplicateCreatedJobCount"))
        assertEquals(0L, longAfter(tree, "terminatedJobCount"), "and it must not end the outer Job")
        assertEquals(91L, longAfter(tree, "id"))
        frame.resume(Unit)
        assertFalse(isJobPublished(91L))
    }

    @Test
    fun testJobTreePayloadIsBalancedJson() {
        freshSession()
        dfxOnJobCreated(81L, 810L, 0L)
        dfxOnJobSuspended(81L, 810L, "User.kt", 9, 0)
        val tree = jobTreeJson()

        var depth = 0
        var inString = false
        var escaped = false
        for (c in tree) {
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (c == '\\') {
                    escaped = true
                } else if (c == '"') {
                    inString = false
                }
                continue
            }
            when (c) {
                '"' -> inString = true
                '{' -> depth++
                '}' -> depth--
            }
        }
        assertEquals(0, depth, "getJobTreeJson must emit one complete JSON object")
        assertTrue(tree.startsWith("{\"jobs\":["), "the payload starts with the jobs array")
        assertTrue(tree.endsWith("}}"), "the payload closes both stats and the tree object")
        logLine("job tree payload is balanced JSON")
    }

    @Test
    fun testDuplicateCreatedIsIdempotent() {
        freshSession()
        dfxOnJobCreated(41L, 500L, 0L)
        dfxOnJobSuspended(41L, 500L, "User.kt", 3, 0)
        dfxOnJobCreated(42L, 500L, 0L) // duplicate creation of the same Job

        val tree = jobTreeJson()
        assertEquals(1L, longAfter(tree, "liveJobCount"))
        assertEquals(2L, longAfter(tree, "createdJobCount"))
        assertEquals(1L, longAfter(tree, "duplicateCreatedJobCount"))
        assertEquals("SUSPENDED", stringAfter(tree, "state"), "a duplicate created must not reset the state to CREATED")
        logLine("duplicate created is idempotent")
    }

    @Test
    fun testCancelAndFailureRemoveRecords() {
        freshSession()
        dfxOnJobCreated(51L, 600L, 0L)
        dfxOnJobCancelled(51L, 600L)
        assertFalse(isJobPublished(600L), "a cancelled Job is removed immediately")
        dfxOnJobCreated(52L, 601L, 0L)
        dfxOnJobFailed(52L, 601L)
        assertFalse(isJobPublished(601L), "a failed Job is removed immediately")
        val tree = jobTreeJson()
        assertEquals(0L, longAfter(tree, "liveJobCount"))
        assertEquals(2L, longAfter(tree, "terminatedJobCount"))
        assertFalse(tree.contains("\"state\":\"COMPLETED\""))
        assertEquals(0L, longAfter(tree, "evictedJobCount"))
    }

    @Test
    fun testBodyCompletionWaitsForActualJobTermination() {
        installTestResolvers()
        freshSession()
        val job = TestJob(92L, 0L, "waiting-parent", observeCompletion = true)
        val completion = RecordingCompletion<Unit>(job)
        val body: suspend () -> Unit = { }
        body.startCoroutine(completion)
        assertNotNull(completion.result, "the coroutine body has returned")
        assertTrue(isJobPublished(92L), "the Job may still be waiting for children")
        assertEquals(0L, longAfter(jobTreeJson(), "terminatedJobCount"))
        val observer = job.onCompletion
        body.startCoroutine(RecordingCompletion<Unit>(job))
        assertSame(observer, job.onCompletion, "duplicate registration must not install another observer")
        job.complete()
        assertFalse(isJobPublished(92L))
        assertEquals(1L, longAfter(jobTreeJson(), "terminatedJobCount"))
        body.startCoroutine(RecordingCompletion<Unit>(job))
        assertFalse(isJobPublished(92L), "synchronous completion during observer registration removes CREATED")
        job.complete()
        assertEquals(2L, longAfter(jobTreeJson(), "terminatedJobCount"))
    }

    @Test
    fun testObserverCanCompleteSynchronouslyDuringRegistration() {
        installTestResolvers()
        freshSession()
        CoroutineAnalysis.installJobCompletionRegistrar { _, onCompletion ->
            onCompletion(null)
            true
        }
        try {
            val completion = RecordingCompletion<Unit>(TestJob(94L, 0L, "already-finished"))
            val body: suspend () -> Unit = { }
            body.startCoroutine(completion)
            assertNotNull(completion.result)
            assertFalse(isJobPublished(94L))
            assertEquals(1L, longAfter(jobTreeJson(), "terminatedJobCount"))
        } finally {
            installTestResolvers()
        }
    }

    @Test
    fun testLateEventsDoNotReadmitFinishedJobs() {
        freshSession()
        dfxOnJobCreated(93L, 93L, 0L)
        dfxOnJobCompleted(93L, 93L)
        dfxOnJobResumed(94L, 93L)
        dfxOnJobSuspended(94L, 93L, "Late.kt", 10, 0)
        assertFalse(isJobPublished(93L))
        assertEquals(0L, longAfter(jobTreeJson(), "liveJobCount"))
        assertEquals(0L, longAfter(jobTreeJson(), "reRegisteredJobCount"))
    }

    @Test
    fun testLateCompletionDoesNotRemoveReusedJobId() {
        freshSession()
        dfxOnJobCreated(101L, 1000L, 0L)
        for (id in 1001L..2024L) dfxOnJobCreated(id, id, 0L)
        assertFalse(isJobPublished(1000L), "the old registration was evicted")
        dfxOnJobCreated(102L, 1000L, 0L)
        dfxOnJobCompleted(101L, 1000L)
        assertTrue(isJobPublished(1000L), "an old completion must not remove the new registration")
        dfxOnJobCompleted(102L, 1000L)
        assertFalse(isJobPublished(1000L))
        dfxOnJobCreated(103L, 1000L, 0L)
        dfxOnJobFailed(102L, 1000L)
        dfxOnJobCancelled(102L, 1000L)
        assertTrue(isJobPublished(1000L), "old terminal events must not end a reused completed id")
        dfxOnJobCompleted(103L, 1000L)
        assertFalse(isJobPublished(1000L))
    }

    @Test
    fun testLabelFallbackRemainsStableAndDoesNotOverrideAnExplicitId() {
        freshSession()
        dfxOnJobCreated(104L, 1040L, 0L)
        dfxOnJobCreated(105L, 104L, 0L)
        dfxOnJobResumed(104L, 0L)
        dfxOnJobSuspended(104L, 0L, "Fallback.kt", 12, 0)
        assertEquals("SUSPENDED", stringAfter(jobJson(1040L), "state"))
        assertEquals("Fallback.kt", stringAfter(jobJson(1040L), "suspendedFile"))
        assertEquals("CREATED", stringAfter(jobJson(104L), "state"), "a label must not select an unrelated numeric id")
        dfxOnJobResumed(104L, 9999L)
        dfxOnJobSuspended(104L, 9999L, "Unknown.kt", 9, 0)
        dfxOnJobNamed(104L, 9999L, "unknown")
        assertEquals("SUSPENDED", stringAfter(jobJson(1040L), "state"))
        assertEquals("Fallback.kt", stringAfter(jobJson(1040L), "suspendedFile"))
        assertEquals("", stringAfter(jobJson(1040L), "name"))
        dfxOnJobCompleted(104L, 0L)
        assertFalse(isJobPublished(1040L))
    }

    @Test
    fun testEvictionCounterRemainsMonotonicAcrossSessions() {
        freshSession()
        val before = dfxCoroutineEvictedCount()
        for (id in 1000L..2024L) dfxOnJobCreated(id, id, 0L)
        assertEquals(before + 1UL, dfxCoroutineEvictedCount())
        assertEquals(1L, longAfter(jobTreeJson(), "evictedJobCount"))
        freshSession()
        assertEquals(before + 1UL, dfxCoroutineEvictedCount(), "the process eviction counter must not reset")
        assertEquals(0L, longAfter(jobTreeJson(), "evictedJobCount"), "tree statistics start a new session")
        for (id in 1000L..2024L) dfxOnJobCreated(id, id, 0L)
        assertEquals(before + 2UL, dfxCoroutineEvictedCount())
        assertEquals(1L, longAfter(jobTreeJson(), "evictedJobCount"))
    }

    @Test
    fun testFrameAliasesStayBoundedAndOriginalCompletionStillWorks() {
        freshSession()
        val sequence = dfxOnJobCreatedTracked(201L, 2000L, 0L)
        assertTrue(sequence != 0L)
        for (label in 202L..4201L) {
            dfxOnJobResumedTracked(label, 2000L, sequence)
            dfxOnJobSuspendedTracked(label, 2000L, sequence, "Worker.kt", 11, 0)
        }
        assertEquals(2L, dfxLabelMappingCount(), "only creation and current frames are retained")
        for (label in 5000L..6000L) {
            assertEquals(sequence, dfxOnJobCreatedTracked(label, 2000L, 0L))
        }
        assertEquals(2L, dfxLabelMappingCount(), "duplicate creation cannot accumulate aliases")
        dfxOnJobTerminated(2000L, sequence)
        assertEquals(0L, dfxLabelMappingCount())
        assertFalse(isJobPublished(2000L))
    }

    @Test
    @OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class, kotlin.native.concurrent.ObsoleteWorkersApi::class)
    fun testCrossThreadResumeBeforeSuspendedProbeKeepsRunningState() {
        installTestResolvers()
        freshSession()
        val worker = Worker.start()
        val running = AtomicInt(0)
        val release = AtomicInt(0)
        var future: Future<Unit>? = null
        var next: Continuation<Unit>? = null
        val job = TestJob(3002L, 0L, "cross-thread-resume")
        val body: suspend () -> Unit = {
            suspendCoroutineUninterceptedOrReturn<Unit> { continuation ->
                future = worker.execute(TransferMode.SAFE, { continuation }) { it.resume(Unit) }
                awaitProbeSignal(running, "Worker did not resume the coroutine")
                COROUTINE_SUSPENDED
            }
            running.store(1)
            awaitProbeSignal(release, "Test did not release the worker")
            suspendCoroutine<Unit> { next = it }
        }
        try {
            body.startCoroutine(RecordingCompletion<Unit>(job))
            assertEquals("RUNNING", stringAfter(jobJson(3002L), "state"))
        } finally {
            release.store(1)
            try {
                future?.result
            } finally {
                worker.requestTermination().result
            }
        }
        assertEquals("SUSPENDED", stringAfter(jobJson(3002L), "state"))
        assertNotNull(next).resume(Unit)
        assertFalse(isJobPublished(3002L))
    }

    @OptIn(kotlin.concurrent.atomics.ExperimentalAtomicApi::class)
    private fun awaitProbeSignal(signal: AtomicInt, failureMessage: String) {
        val started = TimeSource.Monotonic.markNow()
        val timeout = 10.seconds
        val pollIntervalMicros = 1_000u
        while (signal.load() == 0) {
            check(started.elapsedNow() < timeout) { failureMessage }
            usleep(pollIntervalMicros)
        }
    }

    @Test
    fun testStaleSuspensionCannotOverwriteANewerResume() {
        freshSession()
        val sequence = dfxOnJobCreatedTracked(301L, 3001L, 0L)
        val first = dfxBeginResume(301L, 3001L, sequence)
        val second = dfxBeginResume(302L, 3001L, sequence)
        assertTrue(second > first)
        dfxSuspendActivation(301L, 3001L, sequence, first, "Old.kt", 1, 0)
        assertEquals("RUNNING", stringAfter(jobJson(3001L), "state"))
        dfxSuspendActivation(302L, 3001L, sequence, second, "New.kt", 2, 0)
        assertEquals("SUSPENDED", stringAfter(jobJson(3001L), "state"))
        val third = dfxBeginResume(303L, 3001L, sequence)
        dfxSuspendActivation(302L, 3001L, sequence, second, "Old.kt", 3, 0)
        assertEquals("RUNNING", stringAfter(jobJson(3001L), "state"))
        dfxSuspendActivation(303L, 3001L, sequence, third, "Latest.kt", 4, 0)
        assertTrue(jobJson(3001L).contains("Latest.kt"))
    }

    @Test
    fun testRegistrationSequenceRejectsStaleEventsEvenWhenLabelsAreReused() {
        freshSession()
        val old = dfxOnJobCreatedTracked(202L, 2001L, 0L)
        freshSession()
        val current = dfxOnJobCreatedTracked(202L, 2001L, 0L)
        assertNotEquals(old, current)
        dfxOnJobTerminated(2001L, old)
        dfxOnJobResumedTracked(203L, 2001L, old)
        dfxOnJobSuspendedTracked(203L, 2001L, old, "Old.kt", 9, 0)
        assertEquals("CREATED", stringAfter(jobJson(2001L), "state"))
        dfxOnJobTerminated(2001L, current)
        assertFalse(isJobPublished(2001L))
    }

    @Test
    fun testJsonIdReaderUsesOnlyTheUniqueTopLevelInteger() = memScoped {
        val out = alloc<LongVar>()
        fun read(json: String): Boolean {
            val bytes = json.encodeToByteArray()
            val buffer = allocArray<ByteVar>(bytes.size + 1)
            bytes.forEachIndexed { index, value -> buffer[index] = value }
            return dfxReadJsonInt64(buffer, bytes.size.toULong(), "id".cstr.ptr, out.ptr)
        }
        assertTrue(read("""{"meta":{"id":42},"id":7,"other":[true,null,1.5,"text"]}"""))
        assertEquals(7L, out.value)
        assertTrue(read("""{"\u0069\u0064":-9223372036854775808}"""))
        assertEquals(Long.MIN_VALUE, out.value)
        assertTrue(read("""{"id":9223372036854775807}"""))
        assertEquals(Long.MAX_VALUE, out.value)
        val invalid = listOf(
            """{"meta":{"id":42}}""", """{"id":1,"id":2}""", """{"id":"7"}""",
            """{"id":1.0}""", """{"id":1e2}""", """{"id":+1}""", """{"id":01}""",
            """{"id":9223372036854775808}""", """{"id":-9223372036854775809}""",
            """{"id":7,}""", """{"id":7} trailing""", """{"id":7,"x":[1,]}""",
            """{"id":7,"x":"\q"}""", """{"id":1,"\u0069d":2}""",
            "{" + "\"x\":" + "[".repeat(40) + "0" + "]".repeat(40) + ",\"id\":7}",
        )
        for (json in invalid) {
            out.value = 99L
            assertFalse(read(json), "invalid input must be rejected: $json")
            assertEquals(99L, out.value, "a failed read must not overwrite its output")
        }
    }

    @Test
    fun testSnapshotEpochChangesOnlyOnARealEnableTransition() {
        freshSession()
        val first = jobTreeJson()
        val epoch = longAfter(first, "sessionEpoch")
        val snapshot = longAfter(first, "snapshotId")
        assertNotNull(epoch)
        assertNotNull(snapshot)
        assertTrue(first.contains("\"complete\":true,\"warnings\":[]"))
        dfxCoroutineEnable()
        val repeated = jobTreeJson()
        assertEquals(epoch, longAfter(repeated, "sessionEpoch"))
        assertTrue((longAfter(repeated, "snapshotId") ?: 0L) > snapshot)
        freshSession()
        assertTrue((longAfter(jobTreeJson(), "sessionEpoch") ?: 0L) > epoch)
        assertTrue(jobTreeJson().contains("\"complete\":true,\"warnings\":[]"))
    }

    @Test
    fun testDisabledRegistryIgnoresJobEvents() {
        freshSession()
        assertEquals("{\"job\":null}", jobJson(9999L))
        dfxOnJobCreated(61L, 700L, 0L)
        assertEquals(700L, longAfter(jobJson(700L), "id"))
        dfxCoroutineDisable()
        assertFalse(dfxIsCoroutineEnabled())
        var resolverCalls = 0
        CoroutineAnalysis.installJobIdResolver { resolverCalls++; 700L }
        try {
            val body: suspend () -> Unit = {}
            body.startCoroutine(RecordingCompletion<Unit>(EmptyCoroutineContext))
            assertEquals(0, resolverCalls, "disabled creation must return before invoking SDK hooks")
        } finally {
            installTestResolvers()
        }
        assertEquals("{\"job\":null}", jobJson(700L))

        dfxOnJobCreated(62L, 701L, 0L)
        dfxOnJobNamed(61L, 700L, "ignored-name")
        dfxOnJobResumed(61L, 700L)
        dfxOnJobSuspended(61L, 700L, "ignored-file.kt", 42, 0)
        dfxOnJobCompleted(61L, 700L)
        assertFalse(isJobPublished(701L))
        assertEquals("{\"jobs\":[]}", jobTreeJson())
        logLine("disabled registry returns an empty tree and ignores events")
    }
}

// ---------- dfx_api exports (RUNTIME_EXPORT, always linked) ----------

@GCUnsafeCall("KotlinDfxOnJobCreated")
private external fun dfxOnJobCreated(label: Long, jobId: Long, parentId: Long)

@GCUnsafeCall("KotlinDfxOnJobNamed")
private external fun dfxOnJobNamed(label: Long, jobId: Long, name: String)

@GCUnsafeCall("KotlinDfxOnJobResumed")
private external fun dfxOnJobResumed(label: Long, jobId: Long)

@GCUnsafeCall("KotlinDfxOnJobSuspended")
private external fun dfxOnJobSuspended(label: Long, jobId: Long, file: String, line: Int, fromLibrary: Int)

@GCUnsafeCall("KotlinDfxOnJobCompleted")
private external fun dfxOnJobCompleted(label: Long, jobId: Long)

@GCUnsafeCall("KotlinDfxOnJobCancelled")
private external fun dfxOnJobCancelled(label: Long, jobId: Long)

@GCUnsafeCall("KotlinDfxOnJobFailed")
private external fun dfxOnJobFailed(label: Long, jobId: Long)

// The enable, tree and diagnostic helpers use the existing C++ entry points in dfx_api.
// The single-Job query uses its C entry point so the int64_t spelling does not affect linkage.

@GCUnsafeCall("_ZN3dfx27RuntimeDfxOnCoroutineEnableEv")
private external fun dfxCoroutineEnable()

@GCUnsafeCall("_ZN3dfx28RuntimeDfxOnCoroutineDisableEv")
private external fun dfxCoroutineDisable()

@GCUnsafeCall("_ZN3dfx28RuntimeDfxIsCoroutineEnabledEv")
private external fun dfxIsCoroutineEnabled(): Boolean

@GCUnsafeCall("_ZN3dfx24RuntimeDfxGetJobTreeJsonEPcm")
private external fun dfxGetJobTreeJson(buffer: CPointer<ByteVar>, capacity: ULong): Boolean

@GCUnsafeCall("KotlinDfxGetJobJson")
private external fun dfxGetJobJson(buffer: CPointer<ByteVar>, capacity: ULong, jobId: Long): Boolean

@GCUnsafeCall("_ZN3dfx35RuntimeDfxGetCoroutineTableCapacityEv")
private external fun dfxCoroutineTableCapacity(): ULong

@GCUnsafeCall("_ZN3dfx34RuntimeDfxGetCoroutineEvictedCountEv")
private external fun dfxCoroutineEvictedCount(): ULong

@GCUnsafeCall("KotlinDfxOnJobCreatedTracked")
private external fun dfxOnJobCreatedTracked(label: Long, jobId: Long, parentId: Long): Long

@GCUnsafeCall("KotlinDfxOnJobTerminated")
private external fun dfxOnJobTerminated(jobId: Long, registrationId: Long)

@GCUnsafeCall("KotlinDfxGetCoroutineLabelMappingCount")
private external fun dfxLabelMappingCount(): Long

@GCUnsafeCall("KotlinDfxOnJobResumedTracked")
private external fun dfxOnJobResumedTracked(label: Long, jobId: Long, registrationId: Long)

@GCUnsafeCall("KotlinDfxOnJobSuspendedTracked")
private external fun dfxOnJobSuspendedTracked(
    label: Long, jobId: Long, registrationId: Long, file: String, line: Int, fromLibrary: Int,
)

@GCUnsafeCall("RuntimeDfxReadJsonInt64Field")
private external fun dfxReadJsonInt64(
    json: CPointer<ByteVar>, size: ULong, key: CPointer<ByteVar>, out: CPointer<LongVar>,
): Boolean

@GCUnsafeCall("KotlinDfxBeginJobResume")
private external fun dfxBeginResume(label: Long, jobId: Long, sequence: Long): Long

@GCUnsafeCall("KotlinDfxOnJobSuspendedActivation")
private external fun dfxSuspendActivation(
    label: Long, jobId: Long, sequence: Long, activation: Long, file: String, line: Int, fromLibrary: Int,
)
