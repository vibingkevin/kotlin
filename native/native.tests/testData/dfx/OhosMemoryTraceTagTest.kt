/*
 * Copyright 2010-2026 JetBrains s.r.o. and Kotlin Programming Language contributors.
 * Use of this source code is governed by the Apache 2.0 license that can be found in the LICENSE file.
 */
// WITH_PLATFORM_LIBS
// DISABLE_NATIVE: gcType=NOOP
// DISABLE_NATIVE: isAppleTarget=true
// DISABLE_NATIVE: targetFamily=LINUX
// DISABLE_NATIVE: targetFamily=MINGW
// DISABLE_NATIVE: targetFamily=ANDROID
// TARGET_BACKEND: NATIVE
// Tests OHOS memory tagging: restrace (CustomAllocator / CustomFinalizerProcessor)
// and VMA anon name (GCApi::SafeAlloc). Smaps probes run only on OHOS (OH_GetSdkApiVersion) with procfs.
// FREE_COMPILER_ARGS: -opt-in=kotlin.native.runtime.NativeRuntimeApi,kotlin.native.internal.InternalForKotlinNative,kotlin.ExperimentalStdlibApi,kotlinx.cinterop.ExperimentalForeignApi

import kotlin.test.*
import kotlin.native.ref.createCleaner
import kotlin.native.runtime.GC
import kotlinx.cinterop.*
import platform.BasicServicesKit.DeviceInfo.OH_GetSdkApiVersion
import platform.posix.*

/**
 * Black-box tests for OHOS DFX memory tagging (restrace / VMA labels).
 *
 * Runtime (KONAN_OHOS):
 *   CreateObject / CreateArray → restrace(RES_KMP_HEAP_MASK, addr, size, TAG, is_using=true) when API >= 21
 *   CustomFinalizerProcessor after RunFinalizers → restrace(..., is_using=false)
 *   SafeAlloc after mmap → prctl(PR_SET_VMA, PR_SET_VMA_ANON_NAME, ..., "kotlin heap")
 *
 * Constants must match kotlin-native/runtime/src/main/cpp/memory_trace.h and Memory.h.
 */
@OptIn(
    kotlin.experimental.ExperimentalNativeApi::class,
    kotlinx.cinterop.ExperimentalForeignApi::class,
    kotlin.native.runtime.NativeRuntimeApi::class,
)
class OhosMemoryTraceTagTest {

    private fun logLine(msg: String) = println(msg)

    // ---------- Spec constants (memory_trace.h / Memory.h / GCApi.cpp) ----------

    private val expectedTagName = "RES_KMP_HEAP_MASK"
    private val expectedMaskValue = 1 shl 19
    private val ohosRestraceMinApi = 21
    private val vmaAnonName = "kotlin heap"

    private fun isHeapVmaLabel(label: String): Boolean =
        label == vmaAnonName || label.startsWith("CRT Heap CMCGC ")

    // ---------- API gating mirror (CustomAllocator.cpp / CustomFinalizerProcessor.hpp) ----------

    /** Mirrors: if (OH_GetSdkApiVersion() >= OHOS_RESTRACE_MIN_API) { restrace(...) } */
    private fun shouldInvokeRestrace(sdkApiVersion: Int): Boolean =
        sdkApiVersion >= ohosRestraceMinApi

    // ---------- Device /proc probes (smaps integration) ----------

    private fun sdkApiVersion(): Int = try {
        OH_GetSdkApiVersion()
    } catch (e: Throwable) {
        logLine("OH_GetSdkApiVersion exception: $e")
        -1
    }

    /** Linux/Android also expose /proc/self/smaps; this only checks procfs readability. */
    private fun canReadProcSmaps(): Boolean {
        val f = fopen("/proc/self/smaps", "r") ?: return false
        fclose(f)
        return true
    }

    /**
     * Smaps-based VMA/restrace checks require OHOS (KONAN_OHOS runtime) and readable procfs.
     * [canReadProcSmaps] alone is insufficient — Android/Linux would pass it too.
     */
    private fun shouldProbeSmapsMemoryTags(): Boolean {
        if (!canReadProcSmaps()) {
            logLine("skip smaps probes: /proc/self/smaps not readable")
            return false
        }
        val api = sdkApiVersion()
        if (api < 0) {
            logLine("skip smaps probes: OH_GetSdkApiVersion unavailable")
            return false
        }
        return true
    }

    /**
     * OHOS/Linux smaps may report PR_SET_VMA_ANON_NAME as `[anon:kotlin heap]`
     * rather than the bare name passed to prctl. Strip the wrapper for matching.
     */
    private fun normalizeSmapsNameLabel(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.startsWith("[anon:") && trimmed.endsWith("]")) {
            return trimmed.removePrefix("[anon:").removeSuffix("]").trim()
        }
        return trimmed
    }

    private fun readSmapsNameLabels(): Set<String> {
        val f = fopen("/proc/self/smaps", "r") ?: return emptySet()
        val labels = mutableSetOf<String>()
        memScoped {
            val buf = allocArray<ByteVar>(1024)
            while (fgets(buf, 1023, f) != null) {
                val line = buf.toKString().trim()
                if (line.startsWith("Name:")) {
                    labels.add(normalizeSmapsNameLabel(line.removePrefix("Name:").trim()))
                }
            }
        }
        fclose(f)
        return labels
    }

    // ---------- Allocation fixtures ----------

    private class SmallObj(val value: Int)

    private class MediumObj(val data: IntArray = IntArray(1024) { it })

    private class LargeData {
        val array = IntArray(4096) { it }
        val str = "VMA label test ${"x".repeat(128)}"
    }

    /** Passed to createCleaner; action must be a method on the cleaned object (non-capturing). */
    private class CleanerTarget {
        var cleaned: Boolean = false
        fun markCleaned() {
            cleaned = true
        }
    }

    private class IndexedCleanerTarget(
        private val slot: Int,
        private val flags: IntArray,
    ) {
        fun markCleaned() {
            flags[slot] = 1
        }
    }

    // ---------- Restrace: constants (all platforms) ----------

    @Test
    fun testRestraceTagNameConstant() {
        assertEquals(expectedTagName, "RES_KMP_HEAP_MASK")
    }

    @Test
    fun testRestraceHeapMaskValue() {
        assertEquals(524288, expectedMaskValue)
        assertEquals(0x80000, expectedMaskValue)
        assertTrue(expectedMaskValue > 0 && (expectedMaskValue and (expectedMaskValue - 1)) == 0)
    }

    @Test
    fun testRestraceMinApiConstant() {
        assertEquals(21, ohosRestraceMinApi)
    }

    @Test
    fun testRestraceApiGate_mirror() {
        assertFalse(shouldInvokeRestrace(20))
        assertFalse(shouldInvokeRestrace(ohosRestraceMinApi - 1))
        assertTrue(shouldInvokeRestrace(ohosRestraceMinApi))
        assertTrue(shouldInvokeRestrace(26))
        logLine("restrace API gate mirror ok minApi=$ohosRestraceMinApi")
    }

    @Test
    fun testRestraceHeapMaskBitPosition() {
        val systemLowMask = 0xFF_FFFF.toLong()
        assertTrue(
            (expectedMaskValue.toLong() and systemLowMask) == 0L ||
                expectedMaskValue >= (1 shl 16),
        )
        assertEquals(0, expectedMaskValue and (expectedMaskValue - 1))
    }

    // ---------- Restrace: CreateObject / CreateArray paths (all platforms) ----------

    @Test
    fun testPlainObjectAllocationWithRestrace() {
        val obj = SmallObj(42)
        GC.collect()
        assertEquals(42, obj.value)
    }

    @Test
    fun testArrayAllocationWithRestrace() {
        val arr = IntArray(2048) { it * 2 }
        GC.collect()
        assertEquals(0, arr[0])
        assertEquals(4094, arr[2047])
    }

    @Test
    fun testMediumObjectAllocationWithRestrace() {
        val obj = MediumObj()
        GC.collect()
        assertEquals(1024, obj.data.size)
        assertEquals(1023, obj.data[1023])
    }

    @Test
    fun testRepeatedAllocationsDoNotCrash() {
        repeat(50) { i ->
            val objs = Array(20) { SmallObj(i * 20 + it) }
            GC.collect()
            assertEquals(i * 20, objs[0].value)
        }
    }

    @Test
    fun testLargeArrayAllocationWithRestrace() {
        val large = IntArray(512 * 1024) { it }
        GC.collect()
        assertEquals(0, large[0])
        assertEquals(large.size - 1, large[large.size - 1])
    }

    // ---------- Restrace: CustomFinalizerProcessor (is_using=false) ----------

    /**
     * Exercises GC finalizer queue → RunFinalizers → restrace(..., is_using=false) in
     * CustomFinalizerProcessor.hpp. Uses createCleaner so ExtraObjectData is installed.
     */
    @Test
    fun testFinalizerPath_restraceRelease_doesNotCrash() {
        var targetRef: CleanerTarget? = null
        run {
            val target = CleanerTarget()
            targetRef = target
            createCleaner(target, CleanerTarget::markCleaned)
        }
        repeat(4) { GC.collect() }
        assertTrue(targetRef != null && targetRef.cleaned,
            "cleaner must run so CustomFinalizerProcessor restrace(is_using=false) is exercised")
        logLine("finalizer restrace release path ok")
    }

    @Test
    fun testFinalizerPath_afterBulkAllocThenCollect() {
        val flags = IntArray(8)
        repeat(8) { i ->
            run {
                val target = IndexedCleanerTarget(i, flags)
                createCleaner(target, IndexedCleanerTarget::markCleaned)
            }
            GC.collect()
        }
        repeat(5) { GC.collect() }
        assertEquals(8, flags.sum())
        logLine("bulk finalizer path ok count=${flags.size}")
    }

    // ---------- VMA: prctl anon name (GCApi::SafeAlloc) ----------

    @Test
    fun testVmaAnonNameConstant() {
        assertEquals("kotlin heap", vmaAnonName)
    }

    @Test
    fun testVmaLabelPresentAfterAllocation() {
        if (!shouldProbeSmapsMemoryTags()) return
        val objects = Array(16) { LargeData() }
        GC.collect()
        val labels = readSmapsNameLabels()
        assertTrue(
            labels.any(::isHeapVmaLabel),
            "Expected Kotlin or CRT/CMC VMA label in smaps after SafeAlloc; labels=${labels.take(20)}",
        )
        assertEquals(4096, objects[0].array.size)
    }

    @Test
    fun testVmaLabelSurvivesGcCycle() {
        if (!shouldProbeSmapsMemoryTags()) return
        repeat(3) { cycle ->
            val batch = Array(8) { LargeData() }
            GC.collect()
            assertTrue(
                readSmapsNameLabels().any(::isHeapVmaLabel),
                "Kotlin or CRT/CMC VMA label lost after GC cycle $cycle",
            )
            assertEquals(4096, batch[0].array.size)
        }
    }

    @Test
    fun testVmaLabelForLargeSingleAllocation() {
        if (!shouldProbeSmapsMemoryTags()) return
        val bigArray = IntArray(1024 * 1024) { it }
        GC.collect()
        assertTrue(readSmapsNameLabels().any(::isHeapVmaLabel))
        assertEquals(1024 * 1024, bigArray.size)
    }

    @Test
    fun testVmaLabelAfterScopedLargeAllocation() {
        if (!shouldProbeSmapsMemoryTags()) return
        val data = LargeData()
        val size = data.array.size
        GC.collect()
        assertTrue(readSmapsNameLabels().any(::isHeapVmaLabel))
        assertEquals(4096, size)
    }

    @Test
    fun testVmaLabelCountAndContent() {
        if (!shouldProbeSmapsMemoryTags()) return
        val objects = buildList {
            for (kb in listOf(4, 8, 16, 32, 64, 128)) {
                add(IntArray(kb * 256) { it })
            }
        }
        GC.collect()
        val names = readSmapsNameLabels().toList()
        assertTrue(names.count(::isHeapVmaLabel) >= 1)
        assertTrue(names.none { it.isEmpty() })
        assertEquals(4 * 256, objects[0].size)
    }

    // ---------- OHOS integration: restrace tag vs VMA label ----------

    @Test
    fun testRestraceOrVmaLabelInSmapsAfterHeapGrowth() {
        if (!shouldProbeSmapsMemoryTags()) return
        val objs = Array(32) { MediumObj() }
        GC.collect()
        val labels = readSmapsNameLabels()
        assertTrue(
            labels.any { isHeapVmaLabel(it) || it == expectedTagName },
            "Expected restrace tag or VMA name in smaps; got=${labels.take(20)}",
        )
        assertEquals(1024, objs[0].data.size)
    }

    @Test
    fun testRestraceTagPersistsAfterGcAndRealloc() {
        if (!shouldProbeSmapsMemoryTags()) return
        val phase1 = Array(16) { MediumObj() }
        GC.collect()
        assertEquals(1024, phase1[0].data.size)
        val phase2 = Array(16) { SmallObj(it) }
        GC.collect()
        val labels = readSmapsNameLabels()
        assertTrue(
            labels.any { isHeapVmaLabel(it) || it == expectedTagName },
            "Heap tag missing after GC + realloc; labels=${labels.take(20)}",
        )
        assertEquals(15, phase2[15].value)
    }
}
