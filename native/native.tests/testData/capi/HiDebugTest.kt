/*
 * Copyright (C) 2026 Eazytec. All rights reserved.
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

// WITH_PLATFORM_LIBS
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlinx.cinterop.*
import platform.PerformanceAnalysisKit.HiDebug.*

/**
 * HiDebug C API: each function invoked once, split across @Test groups; struct fields not tested separately.
 */
@OptIn(
    kotlin.experimental.ExperimentalNativeApi::class,
    kotlinx.cinterop.ExperimentalForeignApi::class
)
class HiDebugTest {

    private fun logLine(message: String) = println("[stdout] HiDebugTest $message")

    @Test
    fun testEnum_HiDebug_ErrorCode() {
        fun p(name: String, v: Int, expected: Int) { logLine("$name=$v"); assertEquals(expected, v) }
        p("HIDEBUG_SUCCESS", HIDEBUG_SUCCESS.toInt(), 0)
        p("HIDEBUG_INVALID_ARGUMENT", HIDEBUG_INVALID_ARGUMENT.toInt(), 401)
        p("HIDEBUG_TRACE_CAPTURED_ALREADY", HIDEBUG_TRACE_CAPTURED_ALREADY.toInt(), 11400102)
        p("HIDEBUG_NO_PERMISSION", HIDEBUG_NO_PERMISSION.toInt(), 11400103)
        p("HIDEBUG_TRACE_ABNORMAL", HIDEBUG_TRACE_ABNORMAL.toInt(), 11400104)
        p("HIDEBUG_NO_TRACE_RUNNING", HIDEBUG_NO_TRACE_RUNNING.toInt(), 11400105)
        p("HIDEBUG_INVALID_SYMBOLIC_PC_ADDRESS", HIDEBUG_INVALID_SYMBOLIC_PC_ADDRESS.toInt(), 11400200)
        p("HIDEBUG_NOT_SUPPORTED", HIDEBUG_NOT_SUPPORTED.toInt(), 11400300)
        p("HIDEBUG_UNDER_SAMPLING", HIDEBUG_UNDER_SAMPLING.toInt(), 11400301)
        p("HIDEBUG_RESOURCE_UNAVAILABLE", HIDEBUG_RESOURCE_UNAVAILABLE.toInt(), 11400302)
    }

    @Test
    fun testEnum_HiDebug_TraceFlag() {
        fun p(name: String, v: Int, expected: Int) { logLine("$name=$v"); assertEquals(expected, v) }
        p("HIDEBUG_TRACE_FLAG_MAIN_THREAD", HIDEBUG_TRACE_FLAG_MAIN_THREAD.toInt(), 1)
        p("HIDEBUG_TRACE_FLAG_ALL_THREADS", HIDEBUG_TRACE_FLAG_ALL_THREADS.toInt(), 2)
    }

    @Test
    fun testEnum_HiDebug_StackFrameType() {
        fun p(name: String, v: Int, expected: Int) { logLine("$name=$v"); assertEquals(expected, v) }
        p("HIDEBUG_STACK_FRAME_TYPE_JS", HIDEBUG_STACK_FRAME_TYPE_JS.toInt(), 1)
        p("HIDEBUG_STACK_FRAME_TYPE_NATIVE", HIDEBUG_STACK_FRAME_TYPE_NATIVE.toInt(), 2)
    }

    // ---------- CpuUsage ----------

    @Test
    fun testOH_HiDebug_GetSystemCpuUsage() {
        val sysCpu = OH_HiDebug_GetSystemCpuUsage()
        assertNotNull(sysCpu)
        logLine("OH_HiDebug_GetSystemCpuUsage=$sysCpu")
    }

    @Test
    fun testOH_HiDebug_GetAppCpuUsage() {
        val appCpu = OH_HiDebug_GetAppCpuUsage()
        assertNotNull(appCpu)
        logLine("OH_HiDebug_GetAppCpuUsage=$appCpu")
    }

    @Test
    fun testOH_HiDebug_GetAppThreadCpuUsage() {
        memScoped {
            val threadCpu = OH_HiDebug_GetAppThreadCpuUsage()
            assertNotNull(threadCpu)
            logLine("OH_HiDebug_GetAppThreadCpuUsage=ok")
            val threadCpuPtr = alloc<CPointerVar<HiDebug_ThreadCpuUsage>>().apply { value = threadCpu }
            OH_HiDebug_FreeThreadCpuUsage(threadCpuPtr.ptr)
        }
    }

    @Test
    fun testOH_HiDebug_FreeThreadCpuUsage() {
        memScoped {
            val threadCpu = OH_HiDebug_GetAppThreadCpuUsage()
            assertNotNull(threadCpu)
            val threadCpuPtr = alloc<CPointerVar<HiDebug_ThreadCpuUsage>>().apply { value = threadCpu }
            OH_HiDebug_FreeThreadCpuUsage(threadCpuPtr.ptr)
            logLine("OH_HiDebug_FreeThreadCpuUsage=called")
        }
    }

    // ---------- MemoryInfo ----------

    @Test
    fun testOH_HiDebug_GetSystemMemInfo() {
        memScoped {
            val systemMemInfo = alloc<HiDebug_SystemMemInfo>()
            OH_HiDebug_GetSystemMemInfo(systemMemInfo.ptr)
            logLine("OH_HiDebug_GetSystemMemInfo=called")
        }
    }

    @Test
    fun testOH_HiDebug_GetAppNativeMemInfo() {
        memScoped {
            val nativeMemInfo = alloc<HiDebug_NativeMemInfo>()
            OH_HiDebug_GetAppNativeMemInfo(nativeMemInfo.ptr)
            logLine("OH_HiDebug_GetAppNativeMemInfo=called")
        }
    }

    @Test
    fun testOH_HiDebug_GetAppNativeMemInfoWithCache() {
        memScoped {
            val nativeMemInfo = alloc<HiDebug_NativeMemInfo>()
            try { OH_HiDebug_GetAppNativeMemInfoWithCache(nativeMemInfo.ptr, false) } catch (e: Throwable) { logLine("OH_HiDebug_GetAppNativeMemInfoWithCache (API 20) exception: $e") }
            logLine("OH_HiDebug_GetAppNativeMemInfoWithCache=called")
        }
    }

    @Test
    fun testOH_HiDebug_GetAppMemoryLimit() {
        memScoped {
            val memoryLimit = alloc<HiDebug_MemoryLimit>()
            OH_HiDebug_GetAppMemoryLimit(memoryLimit.ptr)
            logLine("OH_HiDebug_GetAppMemoryLimit=called")
        }
    }

    // ---------- TraceAndGraphics ----------

    @Test
    fun testOH_HiDebug_StartAppTraceCapture() {
        memScoped {
            val fileNameBuf = allocArray<ByteVar>(256)
            val rc = OH_HiDebug_StartAppTraceCapture(
                HIDEBUG_TRACE_FLAG_MAIN_THREAD,
                0uL,
                1024u,
                fileNameBuf,
                256u
            )
            assertNotNull(rc)
            logLine("OH_HiDebug_StartAppTraceCapture=$rc")
            OH_HiDebug_StopAppTraceCapture()
        }
    }

    @Test
    fun testOH_HiDebug_StopAppTraceCapture() {
        val rc = OH_HiDebug_StopAppTraceCapture()
        assertNotNull(rc)
        logLine("OH_HiDebug_StopAppTraceCapture=$rc")
    }

    @Test
    fun testOH_HiDebug_GetGraphicsMemory() {
        memScoped {
            val graphicsMem = alloc<UIntVar>()
            val rc = OH_HiDebug_GetGraphicsMemory(graphicsMem.ptr)
            assertNotNull(rc)
            logLine("OH_HiDebug_GetGraphicsMemory=$rc")
        }
    }

    // ---------- MallocDispatch (API 20) ----------

    @Test
    fun testOH_HiDebug_GetDefaultMallocDispatchTable() {
        val defaultDispatch = try { OH_HiDebug_GetDefaultMallocDispatchTable() } catch (e: Throwable) { logLine("OH_HiDebug_GetDefaultMallocDispatchTable (API 20) exception: $e"); null }
        logLine("OH_HiDebug_GetDefaultMallocDispatchTable=ok")
    }

    @Test
    fun testOH_HiDebug_SetMallocDispatchTable() {
        memScoped {
            val defaultDispatch = try { OH_HiDebug_GetDefaultMallocDispatchTable() } catch (e: Throwable) { logLine("OH_HiDebug_GetDefaultMallocDispatchTable (API 20) exception: $e"); null }
            val rc = try { OH_HiDebug_SetMallocDispatchTable(defaultDispatch) } catch (e: Throwable) { logLine("OH_HiDebug_SetMallocDispatchTable (API 20) exception: $e"); HIDEBUG_INVALID_ARGUMENT }
            logLine("OH_HiDebug_SetMallocDispatchTable=$rc")
            try { OH_HiDebug_RestoreMallocDispatchTable() } catch (e: Throwable) { logLine("OH_HiDebug_RestoreMallocDispatchTable (API 20) exception: $e") }
        }
    }

    @Test
    fun testOH_HiDebug_RestoreMallocDispatchTable() {
        memScoped {
            val defaultDispatch = try { OH_HiDebug_GetDefaultMallocDispatchTable() } catch (e: Throwable) { logLine("OH_HiDebug_GetDefaultMallocDispatchTable (API 20) exception: $e"); null }
            try { OH_HiDebug_SetMallocDispatchTable(defaultDispatch) } catch (e: Throwable) { }
            try { OH_HiDebug_RestoreMallocDispatchTable() } catch (e: Throwable) { logLine("OH_HiDebug_RestoreMallocDispatchTable (API 20) exception: $e") }
            logLine("OH_HiDebug_RestoreMallocDispatchTable=called")
        }
    }

    // ---------- Backtrace (API 20) ----------

    @Test
    fun testOH_HiDebug_CreateBacktraceObject() {
        memScoped {
            val backtraceObj = try { OH_HiDebug_CreateBacktraceObject() } catch (e: Throwable) { logLine("OH_HiDebug_CreateBacktraceObject (API 20) exception: $e"); null }
            logLine("OH_HiDebug_CreateBacktraceObject=ok")
            try { OH_HiDebug_DestroyBacktraceObject(backtraceObj) } catch (e: Throwable) { }
        }
    }

    @Test
    fun testOH_HiDebug_BacktraceFromFp() {
        memScoped {
            val backtraceObj = try { OH_HiDebug_CreateBacktraceObject() } catch (e: Throwable) { logLine("OH_HiDebug_CreateBacktraceObject (API 20) exception: $e"); null }
            val pcArray = allocArray<COpaquePointerVar>(16)
            val n = try { OH_HiDebug_BacktraceFromFp(backtraceObj, null, pcArray, 16) } catch (e: Throwable) { logLine("OH_HiDebug_BacktraceFromFp (API 20) exception: $e"); -1 }
            logLine("OH_HiDebug_BacktraceFromFp n=$n")
            try { OH_HiDebug_DestroyBacktraceObject(backtraceObj) } catch (e: Throwable) { }
        }
    }

    @Test
    fun testOH_HiDebug_SymbolicAddress() {
        memScoped {
            val backtraceObj = try { OH_HiDebug_CreateBacktraceObject() } catch (e: Throwable) { logLine("OH_HiDebug_CreateBacktraceObject (API 20) exception: $e"); null }
            val rc = try { OH_HiDebug_SymbolicAddress(backtraceObj, null, null, null) } catch (e: Throwable) { logLine("OH_HiDebug_SymbolicAddress (API 20) exception: $e"); HIDEBUG_INVALID_ARGUMENT }
            logLine("OH_HiDebug_SymbolicAddress=$rc")
            try { OH_HiDebug_DestroyBacktraceObject(backtraceObj) } catch (e: Throwable) { }
        }
    }

    @Test
    fun testOH_HiDebug_DestroyBacktraceObject() {
        memScoped {
            val backtraceObj = try { OH_HiDebug_CreateBacktraceObject() } catch (e: Throwable) { logLine("OH_HiDebug_CreateBacktraceObject (API 20) exception: $e"); null }
            try { OH_HiDebug_DestroyBacktraceObject(backtraceObj) } catch (e: Throwable) { logLine("OH_HiDebug_DestroyBacktraceObject (API 20) exception: $e") }
            logLine("OH_HiDebug_DestroyBacktraceObject=called")
        }
    }

    @Test
    fun testOH_HiDebug_DestroyBacktraceObject_null() {
        try { OH_HiDebug_DestroyBacktraceObject(null) } catch (e: Throwable) { logLine("OH_HiDebug_DestroyBacktraceObject(null) (API 20) exception: $e") }
        logLine("OH_HiDebug_DestroyBacktraceObject(null)=called")
    }

    // ---------- GraphicsSummary / Sampling (API 21/22) ----------

    @Test
    fun testOH_HiDebug_GetGraphicsMemorySummary() {
        memScoped {
            val graphicsSummary = alloc<HiDebug_GraphicsMemorySummary>()
            val rc = try { OH_HiDebug_GetGraphicsMemorySummary(300u, graphicsSummary.ptr) } catch (e: Throwable) { logLine("OH_HiDebug_GetGraphicsMemorySummary (API 21) exception: $e"); HIDEBUG_INVALID_ARGUMENT }
            assertNotNull(rc)
            logLine("OH_HiDebug_GetGraphicsMemorySummary=$rc")
        }
    }

    @Test
    fun testOH_HiDebug_RequestThreadLiteSampling() {
        memScoped {
            val samplerConfig = alloc<HiDebug_ProcessSamplerConfig>().apply {
                tids = null
                size = 0u
                frequency = 0u
                duration = 0u
                reserved = 0u
            }
            val rc = try { OH_HiDebug_RequestThreadLiteSampling(samplerConfig.ptr, null) } catch (e: Throwable) { logLine("OH_HiDebug_RequestThreadLiteSampling (API 22) exception: $e"); HIDEBUG_INVALID_ARGUMENT }
            assertNotNull(rc)
            logLine("OH_HiDebug_RequestThreadLiteSampling=$rc")
        }
    }

    // ---------- API 24+ ----------

    @Test
    fun testEnum_HiDebug_ErrorCode_API24() {
        fun p(name: String, v: Int, expected: Int) { logLine("$name=$v"); assertEquals(expected, v) }
        p("OH_HIDEBUG_TRACE_STORAGE_LIMIT", OH_HIDEBUG_TRACE_STORAGE_LIMIT.toInt(), 11400120)
        p("HIDEBUG_RES_PROF_SUCCESS", HIDEBUG_RES_PROF_SUCCESS.toInt(), 11400400)
        p("HIDEBUG_RES_PROF_INVALID_ARG", HIDEBUG_RES_PROF_INVALID_ARG.toInt(), 11400410)
        p("HIDEBUG_RES_PROF_INVALID_MAX_DURATION", HIDEBUG_RES_PROF_INVALID_MAX_DURATION.toInt(), 11400411)
        p("HIDEBUG_RES_PROF_INVALID_FILTER_SIZE", HIDEBUG_RES_PROF_INVALID_FILTER_SIZE.toInt(), 11400412)
        p("HIDEBUG_RES_PROF_INVALID_MAX_STACK_DEPTH", HIDEBUG_RES_PROF_INVALID_MAX_STACK_DEPTH.toInt(), 11400413)
        p("HIDEBUG_RES_PROF_INVALID_STATISTICS_INTERVAL", HIDEBUG_RES_PROF_INVALID_STATISTICS_INTERVAL.toInt(), 11400414)
        p("HIDEBUG_RES_PROF_INVALID_SAMPLE_INTERVAL", HIDEBUG_RES_PROF_INVALID_SAMPLE_INTERVAL.toInt(), 11400415)
        p("HIDEBUG_RES_PROF_INVALID_RESOURCE_TYPE", HIDEBUG_RES_PROF_INVALID_RESOURCE_TYPE.toInt(), 11400416)
        p("HIDEBUG_RES_PROF_PERMISSION_DENIED", HIDEBUG_RES_PROF_PERMISSION_DENIED.toInt(), 11400420)
        p("HIDEBUG_RES_PROF_ALREADY_STARTED", HIDEBUG_RES_PROF_ALREADY_STARTED.toInt(), 11400421)
        p("HIDEBUG_RES_PROF_NOT_STARTED", HIDEBUG_RES_PROF_NOT_STARTED.toInt(), 11400422)
        p("HIDEBUG_RES_PROF_PROCESS_OVERLIMIT", HIDEBUG_RES_PROF_PROCESS_OVERLIMIT.toInt(), 11400423)
        p("HIDEBUG_RES_PROF_CONFLICT", HIDEBUG_RES_PROF_CONFLICT.toInt(), 11400424)
        p("HIDEBUG_RES_PROF_AUTO_STOPPED_BY_DURATION", HIDEBUG_RES_PROF_AUTO_STOPPED_BY_DURATION.toInt(), 11400425)
        p("HIDEBUG_RES_PROF_DAILY_QUOTA_EXCEEDED", HIDEBUG_RES_PROF_DAILY_QUOTA_EXCEEDED.toInt(), 11400426)
        p("HIDEBUG_RES_PROF_CPU_OVERLOADED", HIDEBUG_RES_PROF_CPU_OVERLOADED.toInt(), 11400427)
        p("HIDEBUG_RES_PROF_MEM_PRESSURE_CRITICAL", HIDEBUG_RES_PROF_MEM_PRESSURE_CRITICAL.toInt(), 11400428)
        p("HIDEBUG_RES_PROF_STORAGE_PRESSURE_CRITICAL", HIDEBUG_RES_PROF_STORAGE_PRESSURE_CRITICAL.toInt(), 11400429)
        p("HIDEBUG_RES_PROF_FAILURE", HIDEBUG_RES_PROF_FAILURE.toInt(), 11400430)
    }

    @Test
    fun testEnum_OH_HiDebug_ResourceType() {
        fun p(name: String, v: Int, expected: Int) { logLine("$name=$v"); assertEquals(expected, v) }
        p("OH_RES_TYPE_FD", OH_HiDebug_ResourceType.OH_RES_TYPE_FD.value.toInt(), 0)
        p("OH_RES_TYPE_THREAD", OH_HiDebug_ResourceType.OH_RES_TYPE_THREAD.value.toInt(), 1)
        p("OH_RES_TYPE_NATIVE", OH_HiDebug_ResourceType.OH_RES_TYPE_NATIVE.value.toInt(), 2)
        p("OH_RES_TYPE_GPU", OH_HiDebug_ResourceType.OH_RES_TYPE_GPU.value.toInt(), 3)
        p("OH_RES_TYPE_GLOBAL_HANDLE", OH_HiDebug_ResourceType.OH_RES_TYPE_GLOBAL_HANDLE.value.toInt(), 4)
    }

    @Test
    fun testRequestTrace() {
        try {
            memScoped {
                val config = alloc<OH_HiDebug_RequestTraceConfig>().apply {
                    identifier = "test".cstr.getPointer(this@memScoped)
                    bufferSizeKb = 1024u
                    durationMs = 1000u
                    reserved = 0u
                }
                val callback = staticCFunction { _: HiDebug_ErrorCode, _: CPointer<ByteVar>? -> }
                val rc = OH_HiDebug_RequestTrace(config.ptr, callback)
                logLine("OH_HiDebug_RequestTrace=$rc")
                assertNotNull(rc)
            }
        } catch (e: Throwable) {
            logLine("OH_HiDebug_RequestTrace (API 24) exception: $e")
        }
    }

    @Test
    fun testStartProfiler() {
        try {
            memScoped {
                val config = alloc<OH_HiDebug_ResProfilerConfig>().apply {
                    maxDuration = 10u
                    filterSize = 0u
                    maxStackDepth = 64u
                    statisticsInterval = 1u
                    sampleInterval = 1024u
                }
                val callback = staticCFunction { _: CPointer<OH_HiDebug_ProfilingResult>? -> }
                val rc = OH_HiDebug_StartProfiler(OH_HiDebug_ResourceType.OH_RES_TYPE_NATIVE, config.ptr, callback)
                logLine("OH_HiDebug_StartProfiler=$rc")
                assertNotNull(rc)
            }
        } catch (e: Throwable) {
            logLine("OH_HiDebug_StartProfiler (API 24) exception: $e")
        }
    }

    @Test
    fun testStopProfiler() {
        try {
            val rc = OH_HiDebug_StopProfiler()
            logLine("OH_HiDebug_StopProfiler=$rc")
            assertNotNull(rc)
        } catch (e: Throwable) {
            logLine("OH_HiDebug_StopProfiler (API 24) exception: $e")
        }
    }

    // ---------- API 26+ ----------

    @Test
    fun testEnum_OH_HiDebug_MemListenerType() {
        fun p(name: String, v: Int, expected: Int) { logLine("$name=$v"); assertEquals(expected, v) }
        p("OH_HIDEBUG_DO_NOTHING", OH_HIDEBUG_DO_NOTHING.toInt(), 0)
        p("OH_HIDEBUG_RUNNING_GC", OH_HIDEBUG_RUNNING_GC.toInt(), 1)
        p("OH_HIDEBUG_DUMP_SNAPSHOT", OH_HIDEBUG_DUMP_SNAPSHOT.toInt(), 2)
    }

    @Test
    fun testRegisterMemDumpListener() {
        try {
            val listener = staticCFunction {
                    _fd: Int,
                    _tag: OH_HiDebug_MemListenerType,
                    _mayReportToOEM: Boolean,
                    _arg: CPointer<ByteVar>? ->
                true
            }
            val rc = OH_HiDebug_RegisterMemDumpListener("test_listener", listener)
            logLine("OH_HiDebug_RegisterMemDumpListener=$rc")
            assertNotNull(rc)
        } catch (e: Throwable) {
            logLine("OH_HiDebug_RegisterMemDumpListener (API 26) exception: $e")
        }
    }

    @Test
    fun testUnregisterMemDumpListener() {
        try {
            val rc = OH_HiDebug_UnregisterMemDumpListener("test_listener")
            logLine("OH_HiDebug_UnregisterMemDumpListener=$rc")
            assertNotNull(rc)
        } catch (e: Throwable) {
            logLine("OH_HiDebug_UnregisterMemDumpListener (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_HiDebug_AcquireAsyncContext() {
        logLine("--- Testing OH_HiDebug_AcquireAsyncContext ---")
        try {
            val result = OH_HiDebug_AcquireAsyncContext()
            assertNotNull(result)
            logLine("OH_HiDebug_AcquireAsyncContext result: $result")
        } catch (e: Throwable) {
            logLine("OH_HiDebug_AcquireAsyncContext (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_HiDebug_PushAsyncContext() {
        logLine("--- Testing OH_HiDebug_PushAsyncContext ---")
        try {
            val ctx = OH_HiDebug_AcquireAsyncContext()
            assertNotNull(ctx)
            OH_HiDebug_PushAsyncContext(ctx)
            logLine("OH_HiDebug_PushAsyncContext invoked, ctx=$ctx")
        } catch (e: Throwable) {
            logLine("OH_HiDebug_PushAsyncContext (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_HiDebug_PopAsyncContext() {
        logLine("--- Testing OH_HiDebug_PopAsyncContext ---")
        try {
            val ctx = OH_HiDebug_AcquireAsyncContext()
            assertNotNull(ctx)
            OH_HiDebug_PushAsyncContext(ctx)
            OH_HiDebug_PopAsyncContext(ctx)
            logLine("OH_HiDebug_PopAsyncContext invoked, ctx=$ctx")
        } catch (e: Throwable) {
            logLine("OH_HiDebug_PopAsyncContext (API 26) exception: $e")
        }
    }

    @Test
    fun testOH_HiDebug_ReleaseAsyncContext() {
        logLine("--- Testing OH_HiDebug_ReleaseAsyncContext ---")
        try {
            val ctx = OH_HiDebug_AcquireAsyncContext()
            assertNotNull(ctx)
            OH_HiDebug_ReleaseAsyncContext(ctx)
            logLine("OH_HiDebug_ReleaseAsyncContext invoked, ctx=$ctx")
        } catch (e: Throwable) {
            logLine("OH_HiDebug_ReleaseAsyncContext (API 26) exception: $e")
        }
    }

    @Test
    fun testEnum_HiDebug_CrashObjType() {
        logLine("--- Testing HiDebug_CrashObjType ---")
        fun p(name: String, v: Int, expected: Int) { logLine("$name=$v"); assertEquals(expected, v) }
        p("HIDEBUG_CRASHOBJ_STRING", HIDEBUG_CRASHOBJ_STRING.toInt(), 0)
        p("HIDEBUG_CRASHOBJ_MEMORY_64B", HIDEBUG_CRASHOBJ_MEMORY_64B.toInt(), 1)
        p("HIDEBUG_CRASHOBJ_MEMORY_256B", HIDEBUG_CRASHOBJ_MEMORY_256B.toInt(), 2)
        p("HIDEBUG_CRASHOBJ_MEMORY_1024B", HIDEBUG_CRASHOBJ_MEMORY_1024B.toInt(), 3)
        p("HIDEBUG_CRASHOBJ_MEMORY_2048B", HIDEBUG_CRASHOBJ_MEMORY_2048B.toInt(), 4)
        p("HIDEBUG_CRASHOBJ_MEMORY_4096B", HIDEBUG_CRASHOBJ_MEMORY_4096B.toInt(), 5)
    }

    @Test
    fun testOH_HiDebug_SetCrashObj() {
        logLine("--- Testing OH_HiDebug_SetCrashObj ---")
        memScoped {
            try {
                val addr = "hidebug-crash-obj".cstr.ptr
                val result = OH_HiDebug_SetCrashObj(HIDEBUG_CRASHOBJ_STRING, addr)
                assertNotNull(result)
                logLine("OH_HiDebug_SetCrashObj result: $result")
            } catch (e: Throwable) {
                logLine("OH_HiDebug_SetCrashObj (API 23) exception: $e")
            }
        }
    }

    @Test
    fun testOH_HiDebug_ResetCrashObj() {
        logLine("--- Testing OH_HiDebug_ResetCrashObj ---")
        memScoped {
            try {
                val addr = "hidebug-crash-obj".cstr.ptr
                val crashObj = OH_HiDebug_SetCrashObj(HIDEBUG_CRASHOBJ_STRING, addr)
                assertNotNull(crashObj)
                OH_HiDebug_ResetCrashObj(crashObj)
                logLine("OH_HiDebug_ResetCrashObj invoked, crashObj=$crashObj")
            } catch (e: Throwable) {
                logLine("OH_HiDebug_ResetCrashObj (API 23) exception: $e")
            }
        }
    }
}
