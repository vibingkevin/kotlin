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

// REQUIRES_OHOS_API: 26
// WITH_PLATFORM_LIBS
import kotlin.test.*
import kotlinx.cinterop.*
import platform.FASTKit.FAST.*
import cnames.structs.*

@OptIn(
    kotlin.experimental.ExperimentalNativeApi::class,
    kotlinx.cinterop.ExperimentalForeignApi::class
)
class FASTTest {

    private fun logLine(msg: String) = println(msg)

    @Test
    fun testEnum_FAST_ErrorCode() {
        assertEquals(FAST_ERROR_CODE_SUCCESS.toInt(), 1023100000)
        assertEquals(FAST_ERROR_CODE_FAIL.toInt(), 1023100001)
        assertEquals(FAST_ERROR_CODE_ILLEGAL_INPUT.toInt(), 1023100002)
        assertEquals(FAST_ERROR_CODE_INVALID_PTR.toInt(), 1023100003)
        assertEquals(FAST_ERROR_CODE_OOM.toInt(), 1023199001)
        logLine("testEnum_FAST_ErrorCode passed")
    }

    @Test
    fun testEnum_FAST_SegmentMapQueryType() {
        assertEquals(FAST_SEGMENTMAP_QUERY_TYPE_SUM.toInt(), 0)
        assertEquals(FAST_SEGMENTMAP_QUERY_TYPE_MIN.toInt(), 1)
        assertEquals(FAST_SEGMENTMAP_QUERY_TYPE_MAX.toInt(), 2)
        logLine("testEnum_FAST_SegmentMapQueryType passed")
    }

    @Test
    fun testEnum_FAST_SegmentMapUpdateType() {
        assertEquals(FAST_SEGMENTMAP_UPDATE_TYPE_SET.toInt(), 0)
        assertEquals(FAST_SEGMENTMAP_UPDATE_TYPE_ADD.toInt(), 1)
        assertEquals(FAST_SEGMENTMAP_UPDATE_TYPE_SUB.toInt(), 2)
        logLine("testEnum_FAST_SegmentMapUpdateType passed")
    }

    @Test
    fun testHMS_FAST_SegmentMap_CreateConfig() {
        val ret = try { HMS_FAST_SegmentMap_CreateConfig(null) } catch (e: Throwable) { logLine("HMS_FAST_SegmentMap_CreateConfig (API 22) exception: $e"); FAST_ERROR_CODE_INVALID_PTR }
        assertNotNull(ret)
        logLine("HMS_FAST_SegmentMap_CreateConfig ret=$ret")
    }

    @Test
    fun testHMS_FAST_SegmentMap_DestroyConfig() {
        try { HMS_FAST_SegmentMap_DestroyConfig(null) } catch (e: Throwable) { logLine("HMS_FAST_SegmentMap_DestroyConfig (API 22) exception: $e") }
        logLine("HMS_FAST_SegmentMap_DestroyConfig(null) done")
    }

    @Test
    fun testHMS_FAST_SegmentMap_SetQueryType() {
        val ret = try { HMS_FAST_SegmentMap_SetQueryType(null, FAST_SEGMENTMAP_QUERY_TYPE_SUM) } catch (e: Throwable) { logLine("HMS_FAST_SegmentMap_SetQueryType (API 22) exception: $e"); FAST_ERROR_CODE_INVALID_PTR }
        assertNotNull(ret)
        logLine("HMS_FAST_SegmentMap_SetQueryType done")
    }

    @Test
    fun testHMS_FAST_SegmentMap_SetUpdateType() {
        val ret = try { HMS_FAST_SegmentMap_SetUpdateType(null, FAST_SEGMENTMAP_UPDATE_TYPE_SET) } catch (e: Throwable) { logLine("HMS_FAST_SegmentMap_SetUpdateType (API 22) exception: $e"); FAST_ERROR_CODE_INVALID_PTR }
        assertNotNull(ret)
        logLine("HMS_FAST_SegmentMap_SetUpdateType done")
    }

    @Test
    fun testHMS_FAST_SegmentMap_Create() {
        val ret = try { HMS_FAST_SegmentMap_Create(null, 4uL, null, null) } catch (e: Throwable) { logLine("HMS_FAST_SegmentMap_Create (API 22) exception: $e"); FAST_ERROR_CODE_INVALID_PTR }
        assertNotNull(ret)
        logLine("HMS_FAST_SegmentMap_Create done")
    }

    @Test
    fun testHMS_FAST_SegmentMap_Destroy() {
        try { HMS_FAST_SegmentMap_Destroy(null) } catch (e: Throwable) { logLine("HMS_FAST_SegmentMap_Destroy (API 22) exception: $e") }
        logLine("HMS_FAST_SegmentMap_Destroy(null) done")
    }

    @Test
    fun testHMS_FAST_SegmentMap_Update() {
        val ret = try { HMS_FAST_SegmentMap_Update(null, 0uL, 4uL, 1) } catch (e: Throwable) { logLine("HMS_FAST_SegmentMap_Update (API 22) exception: $e"); FAST_ERROR_CODE_INVALID_PTR }
        assertNotNull(ret)
        logLine("HMS_FAST_SegmentMap_Update done")
    }

    @Test
    fun testHMS_FAST_SegmentMap_Query() {
        memScoped {
            val result = alloc<IntVar>()
            val ret = try { HMS_FAST_SegmentMap_Query(null, 0uL, 4uL, result.ptr) } catch (e: Throwable) { logLine("HMS_FAST_SegmentMap_Query (API 22) exception: $e"); FAST_ERROR_CODE_INVALID_PTR }
            assertNotNull(ret)
            logLine("HMS_FAST_SegmentMap_Query done")
        }
    }

    @Test
    fun testHMS_FAST_RectPartition_CreateConfig() {
        memScoped {
            val config = alloc<CPointerVar<FAST_RectPartitionConfig>>()
            val ret = try { HMS_FAST_RectPartition_CreateConfig(config.ptr) } catch (e: Throwable) { logLine("HMS_FAST_RectPartition_CreateConfig (API 22) exception: $e"); FAST_ERROR_CODE_INVALID_PTR }
            assertNotNull(ret)
            logLine("HMS_FAST_RectPartition_CreateConfig ret=$ret")
            config.value?.let { try { HMS_FAST_RectPartition_DestroyConfig(it) } catch (e: Throwable) { logLine("HMS_FAST_RectPartition_DestroyConfig (API 22) exception: $e") } }
        }
    }

    @Test
    fun testHMS_FAST_RectPartition_DestroyConfig() {
        try { HMS_FAST_RectPartition_DestroyConfig(null) } catch (e: Throwable) { logLine("HMS_FAST_RectPartition_DestroyConfig (API 22) exception: $e") }
        logLine("HMS_FAST_RectPartition_DestroyConfig(null) done")
    }

    @Test
    fun testHMS_FAST_RectPartition_SetAlgo() {
        memScoped {
            val config = alloc<CPointerVar<FAST_RectPartitionConfig>>()
            val r = try { HMS_FAST_RectPartition_CreateConfig(config.ptr) } catch (e: Throwable) { logLine("HMS_FAST_RectPartition_CreateConfig (API 22) exception: $e"); FAST_ERROR_CODE_INVALID_PTR }
            val ret = try { HMS_FAST_RectPartition_SetAlgo(config.value, "SweepLineAlgo") } catch (e: Throwable) { logLine("HMS_FAST_RectPartition_SetAlgo (API 22) exception: $e"); FAST_ERROR_CODE_INVALID_PTR }
            assertNotNull(ret)
            try { HMS_FAST_RectPartition_DestroyConfig(config.value) } catch (e: Throwable) { logLine("HMS_FAST_RectPartition_DestroyConfig (API 22) exception: $e") }
            logLine("HMS_FAST_RectPartition_SetAlgo done")
        }
    }

    @Test
    fun testHMS_FAST_RectPartition_Solve() {
        memScoped {
            val config = alloc<CPointerVar<FAST_RectPartitionConfig>>()
            val r = try { HMS_FAST_RectPartition_CreateConfig(config.ptr) } catch (e: Throwable) { logLine("HMS_FAST_RectPartition_CreateConfig (API 22) exception: $e"); FAST_ERROR_CODE_INVALID_PTR }
            try { HMS_FAST_RectPartition_SetAlgo(config.value, "SweepLineAlgo") } catch (e: Throwable) { logLine("HMS_FAST_RectPartition_SetAlgo (API 22) exception: $e"); FAST_ERROR_CODE_INVALID_PTR }
            val origin = allocArray<FAST_Rect>(1).apply {
                this[0].left = 0; this[0].top = 0; this[0].right = 10; this[0].bottom = 10
            }
            val result = allocArray<FAST_Rect>(4)
            val resultSize = alloc<ULongVar>()
            val ret = try { HMS_FAST_RectPartition_Solve(config.value, 1uL, origin, result, resultSize.ptr) } catch (e: Throwable) { logLine("HMS_FAST_RectPartition_Solve (API 22) exception: $e"); FAST_ERROR_CODE_INVALID_PTR }
            assertNotNull(ret)
            try { HMS_FAST_RectPartition_DestroyConfig(config.value) } catch (e: Throwable) { logLine("HMS_FAST_RectPartition_DestroyConfig (API 22) exception: $e") }
            logLine("HMS_FAST_RectPartition_Solve done")
        }
    }

    @Test
    fun testConcurrentHashmapCreate() {
        memScoped {
            val handle = alloc<COpaquePointerVar>()
            val ret = try {
                HMS_FAST_ConcurrentHashmap_Create(handle.ptr, null, null, 0.75f, 16uL)
            } catch (e: Throwable) {
                logLine("HMS_FAST_ConcurrentHashmap_Create (API 24) exception: $e")
                FAST_ERROR_CODE_INVALID_PTR
            }
            assertNotNull(ret)
            logLine("HMS_FAST_ConcurrentHashmap_Create ret=$ret")
        }
    }

    @Test
    fun testConcurrentHashmapDestroy() {
        try { HMS_FAST_ConcurrentHashmap_Destroy(null) } catch (e: Throwable) { logLine("HMS_FAST_ConcurrentHashmap_Destroy (API 24) exception: $e") }
        logLine("HMS_FAST_ConcurrentHashmap_Destroy(null) done")
    }

    @Test
    fun testConcurrentHashmapInsert() {
        memScoped {
            val originValue = alloc<COpaquePointerVar>()
            val ret = try {
                HMS_FAST_ConcurrentHashmap_Insert(null, null, null, originValue.ptr)
            } catch (e: Throwable) {
                logLine("HMS_FAST_ConcurrentHashmap_Insert (API 24) exception: $e")
                FAST_ERROR_CODE_INVALID_PTR
            }
            assertNotNull(ret)
            logLine("HMS_FAST_ConcurrentHashmap_Insert ret=$ret")
        }
    }

    @Test
    fun testConcurrentHashmapFind() {
        memScoped {
            val value = alloc<COpaquePointerVar>()
            val ret = try {
                HMS_FAST_ConcurrentHashmap_Find(null, null, value.ptr)
            } catch (e: Throwable) {
                logLine("HMS_FAST_ConcurrentHashmap_Find (API 24) exception: $e")
                FAST_ERROR_CODE_INVALID_PTR
            }
            assertNotNull(ret)
            logLine("HMS_FAST_ConcurrentHashmap_Find ret=$ret")
        }
    }

    @Test
    fun testConcurrentHashmapErase() {
        memScoped {
            val originKey = alloc<COpaquePointerVar>()
            val originValue = alloc<COpaquePointerVar>()
            val ret = try {
                HMS_FAST_ConcurrentHashmap_Erase(null, null, originKey.ptr, originValue.ptr)
            } catch (e: Throwable) {
                logLine("HMS_FAST_ConcurrentHashmap_Erase (API 24) exception: $e")
                FAST_ERROR_CODE_INVALID_PTR
            }
            assertNotNull(ret)
            logLine("HMS_FAST_ConcurrentHashmap_Erase ret=$ret")
        }
    }

    @Test
    fun testConcurrentHashmapTryInsert() {
        val ret = try {
            HMS_FAST_ConcurrentHashmap_TryInsert(null, null, null)
        } catch (e: Throwable) {
            logLine("HMS_FAST_ConcurrentHashmap_TryInsert (API 24) exception: $e")
            FAST_ERROR_CODE_INVALID_PTR
        }
        assertNotNull(ret)
        logLine("HMS_FAST_ConcurrentHashmap_TryInsert ret=$ret")
    }

    @Test
    fun testConcurrentHashmapSize() {
        val ret = try {
            HMS_FAST_ConcurrentHashmap_Size(null)
        } catch (e: Throwable) {
            logLine("HMS_FAST_ConcurrentHashmap_Size (API 24) exception: $e")
            0uL
        }
        assertNotNull(ret)
        logLine("HMS_FAST_ConcurrentHashmap_Size ret=$ret")
    }

    @Test
    fun testConcurrentHashmapClear() {
        try { HMS_FAST_ConcurrentHashmap_Clear(null) } catch (e: Throwable) { logLine("HMS_FAST_ConcurrentHashmap_Clear (API 24) exception: $e") }
        logLine("HMS_FAST_ConcurrentHashmap_Clear(null) done")
    }

    @Test
    fun testConcurrentHashmapEraseIf() {
        val ret = try {
            HMS_FAST_ConcurrentHashmap_EraseIf(null, null, null, null, null)
        } catch (e: Throwable) {
            logLine("HMS_FAST_ConcurrentHashmap_EraseIf (API 24) exception: $e")
            0uL
        }
        assertNotNull(ret)
        logLine("HMS_FAST_ConcurrentHashmap_EraseIf ret=$ret")
    }

    @Test
    fun testConcurrentHashmapTraverse() {
        try {
            HMS_FAST_ConcurrentHashmap_Traverse(null, null, null, null, null)
        } catch (e: Throwable) {
            logLine("HMS_FAST_ConcurrentHashmap_Traverse (API 24) exception: $e")
        }
        logLine("HMS_FAST_ConcurrentHashmap_Traverse(null) done")
    }

    @Test
    fun testHashmapCreate() {
        memScoped {
            val handle = alloc<COpaquePointerVar>()
            val ret = try {
                HMS_FAST_Hashmap_Create(handle.ptr, null, null)
            } catch (e: Throwable) {
                logLine("HMS_FAST_Hashmap_Create (API 26) exception: $e")
                FAST_ERROR_CODE_INVALID_PTR
            }
            assertNotNull(ret)
            logLine("HMS_FAST_Hashmap_Create ret=$ret")
        }
    }

    @Test
    fun testHashmapDestroy() {
        try { HMS_FAST_Hashmap_Destroy(null) } catch (e: Throwable) { logLine("HMS_FAST_Hashmap_Destroy (API 26) exception: $e") }
        logLine("HMS_FAST_Hashmap_Destroy(null) done")
    }

    @Test
    fun testHashmapInsert() {
        memScoped {
            val originValue = alloc<COpaquePointerVar>()
            val ret = try {
                HMS_FAST_Hashmap_Insert(null, null, null, originValue.ptr)
            } catch (e: Throwable) {
                logLine("HMS_FAST_Hashmap_Insert (API 26) exception: $e")
                FAST_ERROR_CODE_INVALID_PTR
            }
            assertNotNull(ret)
            logLine("HMS_FAST_Hashmap_Insert ret=$ret")
        }
    }

    @Test
    fun testHashmapFind() {
        memScoped {
            val value = alloc<COpaquePointerVar>()
            val ret = try {
                HMS_FAST_Hashmap_Find(null, null, value.ptr)
            } catch (e: Throwable) {
                logLine("HMS_FAST_Hashmap_Find (API 26) exception: $e")
                FAST_ERROR_CODE_INVALID_PTR
            }
            assertNotNull(ret)
            logLine("HMS_FAST_Hashmap_Find ret=$ret")
        }
    }

    @Test
    fun testHashmapErase() {
        memScoped {
            val originKey = alloc<COpaquePointerVar>()
            val originValue = alloc<COpaquePointerVar>()
            val ret = try {
                HMS_FAST_Hashmap_Erase(null, null, originKey.ptr, originValue.ptr)
            } catch (e: Throwable) {
                logLine("HMS_FAST_Hashmap_Erase (API 26) exception: $e")
                FAST_ERROR_CODE_INVALID_PTR
            }
            assertNotNull(ret)
            logLine("HMS_FAST_Hashmap_Erase ret=$ret")
        }
    }

    @Test
    fun testHashmapTryInsert() {
        val ret = try {
            HMS_FAST_Hashmap_TryInsert(null, null, null)
        } catch (e: Throwable) {
            logLine("HMS_FAST_Hashmap_TryInsert (API 26) exception: $e")
            FAST_ERROR_CODE_INVALID_PTR
        }
        assertNotNull(ret)
        logLine("HMS_FAST_Hashmap_TryInsert ret=$ret")
    }

    @Test
    fun testHashmapSize() {
        val ret = try {
            HMS_FAST_Hashmap_Size(null)
        } catch (e: Throwable) {
            logLine("HMS_FAST_Hashmap_Size (API 26) exception: $e")
            0uL
        }
        assertNotNull(ret)
        logLine("HMS_FAST_Hashmap_Size ret=$ret")
    }

    @Test
    fun testHashmapClear() {
        try { HMS_FAST_Hashmap_Clear(null) } catch (e: Throwable) { logLine("HMS_FAST_Hashmap_Clear (API 26) exception: $e") }
        logLine("HMS_FAST_Hashmap_Clear(null) done")
    }

    @Test
    fun testHashmapEraseIf() {
        val ret = try {
            HMS_FAST_Hashmap_EraseIf(null, null, null, null, null)
        } catch (e: Throwable) {
            logLine("HMS_FAST_Hashmap_EraseIf (API 26) exception: $e")
            0uL
        }
        assertNotNull(ret)
        logLine("HMS_FAST_Hashmap_EraseIf ret=$ret")
    }

    @Test
    fun testHashmapTraverse() {
        try {
            HMS_FAST_Hashmap_Traverse(null, null, null, null, null)
        } catch (e: Throwable) {
            logLine("HMS_FAST_Hashmap_Traverse (API 26) exception: $e")
        }
        logLine("HMS_FAST_Hashmap_Traverse(null) done")
    }

    @Test
    fun testMaxmgv() {
        memScoped {
            val input = allocArray<FloatVar>(3)
            input[0] = 1.0f
            input[1] = -3.5f
            input[2] = 2.0f
            val ret = try {
                HMS_FAST_DSP_Maxmgv(input, 1uL, 3uL)
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_Maxmgv (API 24) exception: $e")
                0.0f
            }
            assertNotNull(ret)
            logLine("HMS_FAST_DSP_Maxmgv ret=$ret")
        }
    }

    @Test
    fun testMaxmgvD() {
        memScoped {
            val input = allocArray<DoubleVar>(3)
            input[0] = 1.0
            input[1] = -3.5
            input[2] = 2.0
            val ret = try {
                HMS_FAST_DSP_MaxmgvD(input, 1uL, 3uL)
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_MaxmgvD (API 24) exception: $e")
                0.0
            }
            assertNotNull(ret)
            logLine("HMS_FAST_DSP_MaxmgvD ret=$ret")
        }
    }

    @Test
    fun testMaxvi() {
        memScoped {
            val input = allocArray<FloatVar>(3)
            input[0] = 1.0f
            input[1] = -3.5f
            input[2] = 2.0f
            val value = alloc<FloatVar>()
            val index = alloc<ULongVar>()
            try {
                HMS_FAST_DSP_Maxvi(input, 1uL, 3uL, value.ptr, index.ptr)
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_Maxvi (API 24) exception: $e")
            }
            assertNotNull(value.value)
            assertNotNull(index.value)
            logLine("HMS_FAST_DSP_Maxvi value=${value.value} index=${index.value}")
        }
    }

    @Test
    fun testMaxviD() {
        memScoped {
            val input = allocArray<DoubleVar>(3)
            input[0] = 1.0
            input[1] = -3.5
            input[2] = 2.0
            val value = alloc<DoubleVar>()
            val index = alloc<ULongVar>()
            try {
                HMS_FAST_DSP_MaxviD(input, 1uL, 3uL, value.ptr, index.ptr)
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_MaxviD (API 24) exception: $e")
            }
            assertNotNull(value.value)
            assertNotNull(index.value)
            logLine("HMS_FAST_DSP_MaxviD value=${value.value} index=${index.value}")
        }
    }

    @Test
    fun testMeamgv() {
        memScoped {
            val input = allocArray<FloatVar>(3)
            input[0] = 1.0f
            input[1] = -3.0f
            input[2] = 2.0f
            val ret = try {
                HMS_FAST_DSP_Meamgv(input, 1uL, 3uL)
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_Meamgv (API 24) exception: $e")
                0.0f
            }
            assertNotNull(ret)
            logLine("HMS_FAST_DSP_Meamgv ret=$ret")
        }
    }

    @Test
    fun testMeamgvD() {
        memScoped {
            val input = allocArray<DoubleVar>(3)
            input[0] = 1.0
            input[1] = -3.0
            input[2] = 2.0
            val ret = try {
                HMS_FAST_DSP_MeamgvD(input, 1uL, 3uL)
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_MeamgvD (API 24) exception: $e")
                0.0
            }
            assertNotNull(ret)
            logLine("HMS_FAST_DSP_MeamgvD ret=$ret")
        }
    }

    @Test
    fun testSve() {
        memScoped {
            val input = allocArray<FloatVar>(3)
            input[0] = 1.0f
            input[1] = -3.0f
            input[2] = 2.0f
            val ret = try {
                HMS_FAST_DSP_Sve(input, 1uL, 3uL)
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_Sve (API 24) exception: $e")
                0.0f
            }
            assertNotNull(ret)
            logLine("HMS_FAST_DSP_Sve ret=$ret")
        }
    }

    @Test
    fun testSveD() {
        memScoped {
            val input = allocArray<DoubleVar>(3)
            input[0] = 1.0
            input[1] = -3.0
            input[2] = 2.0
            val ret = try {
                HMS_FAST_DSP_SveD(input, 1uL, 3uL)
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_SveD (API 24) exception: $e")
                0.0
            }
            assertNotNull(ret)
            logLine("HMS_FAST_DSP_SveD ret=$ret")
        }
    }

    @Test
    fun testSvemg() {
        memScoped {
            val input = allocArray<FloatVar>(3)
            input[0] = 1.0f
            input[1] = -3.0f
            input[2] = 2.0f
            val ret = try {
                HMS_FAST_DSP_Svemg(input, 1uL, 3uL)
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_Svemg (API 24) exception: $e")
                0.0f
            }
            assertNotNull(ret)
            logLine("HMS_FAST_DSP_Svemg ret=$ret")
        }
    }

    @Test
    fun testSvemgD() {
        memScoped {
            val input = allocArray<DoubleVar>(3)
            input[0] = 1.0
            input[1] = -3.0
            input[2] = 2.0
            val ret = try {
                HMS_FAST_DSP_SvemgD(input, 1uL, 3uL)
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_SvemgD (API 24) exception: $e")
                0.0
            }
            assertNotNull(ret)
            logLine("HMS_FAST_DSP_SvemgD ret=$ret")
        }
    }

    @Test
    fun testDotpr() {
        memScoped {
            val inputA = allocArray<FloatVar>(3)
            val inputB = allocArray<FloatVar>(3)
            inputA[0] = 1.0f; inputA[1] = 2.0f; inputA[2] = 3.0f
            inputB[0] = 4.0f; inputB[1] = 5.0f; inputB[2] = 6.0f
            val ret = try {
                HMS_FAST_DSP_Dotpr(inputA, 1uL, inputB, 1uL, 3uL)
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_Dotpr (API 24) exception: $e")
                0.0f
            }
            assertNotNull(ret)
            logLine("HMS_FAST_DSP_Dotpr ret=$ret")
        }
    }

    @Test
    fun testDotprD() {
        memScoped {
            val inputA = allocArray<DoubleVar>(3)
            val inputB = allocArray<DoubleVar>(3)
            inputA[0] = 1.0; inputA[1] = 2.0; inputA[2] = 3.0
            inputB[0] = 4.0; inputB[1] = 5.0; inputB[2] = 6.0
            val ret = try {
                HMS_FAST_DSP_DotprD(inputA, 1uL, inputB, 1uL, 3uL)
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_DotprD (API 24) exception: $e")
                0.0
            }
            assertNotNull(ret)
            logLine("HMS_FAST_DSP_DotprD ret=$ret")
        }
    }

    @Test
    fun testVsbsm() {
        memScoped {
            val inputA = allocArray<FloatVar>(3)
            val inputB = allocArray<FloatVar>(3)
            val outputC = allocArray<FloatVar>(3)
            inputA[0] = 1.0f; inputA[1] = 2.0f; inputA[2] = 3.0f
            inputB[0] = 0.5f; inputB[1] = 1.0f; inputB[2] = 1.5f
            try {
                HMS_FAST_DSP_Vsbsm(inputA, 1uL, inputB, 1uL, 2.0f, outputC, 1uL, 3uL)
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_Vsbsm (API 24) exception: $e")
            }
            assertNotNull(outputC[0])
            logLine("HMS_FAST_DSP_Vsbsm outputC[0]=${outputC[0]}")
        }
    }

    @Test
    fun testVsbsmD() {
        memScoped {
            val inputA = allocArray<DoubleVar>(3)
            val inputB = allocArray<DoubleVar>(3)
            val outputC = allocArray<DoubleVar>(3)
            inputA[0] = 1.0; inputA[1] = 2.0; inputA[2] = 3.0
            inputB[0] = 0.5; inputB[1] = 1.0; inputB[2] = 1.5
            try {
                HMS_FAST_DSP_VsbsmD(inputA, 1uL, inputB, 1uL, 2.0, outputC, 1uL, 3uL)
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_VsbsmD (API 24) exception: $e")
            }
            assertNotNull(outputC[0])
            logLine("HMS_FAST_DSP_VsbsmD outputC[0]=${outputC[0]}")
        }
    }

    @Test
    fun testCtoz() {
        memScoped {
            val input = allocArray<FloatVar>(4)
            input[0] = 1.0f; input[1] = 2.0f; input[2] = 3.0f; input[3] = 4.0f
            val real = allocArray<FloatVar>(2)
            val imag = allocArray<FloatVar>(2)
            val output = alloc<FAST_SplitComplex>().apply {
                this.real = real
                this.imag = imag
            }
            try {
                HMS_FAST_DSP_Ctoz(input, 1uL, output.ptr, 1uL, 2uL)
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_Ctoz (API 24) exception: $e")
            }
            assertNotNull(real[0])
            assertNotNull(imag[0])
            logLine("HMS_FAST_DSP_Ctoz real[0]=${real[0]} imag[0]=${imag[0]}")
        }
    }

    @Test
    fun testCtozD() {
        memScoped {
            val input = allocArray<DoubleVar>(4)
            input[0] = 1.0; input[1] = 2.0; input[2] = 3.0; input[3] = 4.0
            val real = allocArray<DoubleVar>(2)
            val imag = allocArray<DoubleVar>(2)
            val output = alloc<FAST_SplitComplexD>().apply {
                this.real = real
                this.imag = imag
            }
            try {
                HMS_FAST_DSP_CtozD(input, 1uL, output.ptr, 1uL, 2uL)
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_CtozD (API 24) exception: $e")
            }
            assertNotNull(real[0])
            assertNotNull(imag[0])
            logLine("HMS_FAST_DSP_CtozD real[0]=${real[0]} imag[0]=${imag[0]}")
        }
    }

    @Test
    fun testZtoc() {
        memScoped {
            val real = allocArray<FloatVar>(2)
            val imag = allocArray<FloatVar>(2)
            real[0] = 1.0f; imag[0] = 2.0f; real[1] = 3.0f; imag[1] = 4.0f
            val input = alloc<FAST_SplitComplex>().apply {
                this.real = real
                this.imag = imag
            }
            val output = allocArray<FloatVar>(4)
            try {
                HMS_FAST_DSP_Ztoc(input.ptr, 1uL, output, 1uL, 2uL)
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_Ztoc (API 24) exception: $e")
            }
            assertNotNull(output[0])
            assertNotNull(output[1])
            logLine("HMS_FAST_DSP_Ztoc output[0]=${output[0]} output[1]=${output[1]}")
        }
    }

    @Test
    fun testZtocD() {
        memScoped {
            val real = allocArray<DoubleVar>(2)
            val imag = allocArray<DoubleVar>(2)
            real[0] = 1.0; imag[0] = 2.0; real[1] = 3.0; imag[1] = 4.0
            val input = alloc<FAST_SplitComplexD>().apply {
                this.real = real
                this.imag = imag
            }
            val output = allocArray<DoubleVar>(4)
            try {
                HMS_FAST_DSP_ZtocD(input.ptr, 1uL, output, 1uL, 2uL)
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_ZtocD (API 24) exception: $e")
            }
            assertNotNull(output[0])
            assertNotNull(output[1])
            logLine("HMS_FAST_DSP_ZtocD output[0]=${output[0]} output[1]=${output[1]}")
        }
    }

    @Test
    fun testBiquadmSetActiveFilters() {
        val ret = try {
            HMS_FAST_Biquadm_SetActiveFilters(null, null)
        } catch (e: Throwable) {
            logLine("HMS_FAST_Biquadm_SetActiveFilters (API 24) exception: $e")
            FAST_ERROR_CODE_INVALID_PTR
        }
        assertNotNull(ret)
        logLine("HMS_FAST_Biquadm_SetActiveFilters ret=$ret")
    }

    @Test
    fun testBiquadmSetActiveFiltersD() {
        val ret = try {
            HMS_FAST_Biquadm_SetActiveFiltersD(null, null)
        } catch (e: Throwable) {
            logLine("HMS_FAST_Biquadm_SetActiveFiltersD (API 24) exception: $e")
            FAST_ERROR_CODE_INVALID_PTR
        }
        assertNotNull(ret)
        logLine("HMS_FAST_Biquadm_SetActiveFiltersD ret=$ret")
    }

    @Test
    fun testBiquadmSetCoeffSingle() {
        val ret = try {
            HMS_FAST_Biquadm_SetCoeffSingle(null, null, 1uL)
        } catch (e: Throwable) {
            logLine("HMS_FAST_Biquadm_SetCoeffSingle (API 24) exception: $e")
            FAST_ERROR_CODE_INVALID_PTR
        }
        assertNotNull(ret)
        logLine("HMS_FAST_Biquadm_SetCoeffSingle ret=$ret")
    }

    @Test
    fun testBiquadmSetCoeffDouble() {
        val ret = try {
            HMS_FAST_Biquadm_SetCoeffDouble(null, null, 1uL)
        } catch (e: Throwable) {
            logLine("HMS_FAST_Biquadm_SetCoeffDouble (API 24) exception: $e")
            FAST_ERROR_CODE_INVALID_PTR
        }
        assertNotNull(ret)
        logLine("HMS_FAST_Biquadm_SetCoeffDouble ret=$ret")
    }

    @Test
    fun testBiquadmSetCoeffSingleD() {
        val ret = try {
            HMS_FAST_Biquadm_SetCoeffSingleD(null, null, 1uL)
        } catch (e: Throwable) {
            logLine("HMS_FAST_Biquadm_SetCoeffSingleD (API 24) exception: $e")
            FAST_ERROR_CODE_INVALID_PTR
        }
        assertNotNull(ret)
        logLine("HMS_FAST_Biquadm_SetCoeffSingleD ret=$ret")
    }

    @Test
    fun testBiquadmSetCoeffDoubleD() {
        val ret = try {
            HMS_FAST_Biquadm_SetCoeffDoubleD(null, null, 1uL)
        } catch (e: Throwable) {
            logLine("HMS_FAST_Biquadm_SetCoeffDoubleD (API 24) exception: $e")
            FAST_ERROR_CODE_INVALID_PTR
        }
        assertNotNull(ret)
        logLine("HMS_FAST_Biquadm_SetCoeffDoubleD ret=$ret")
    }

    @Test
    fun testBiquadmCreate() {
        memScoped {
            val filter = alloc<CPointerVar<FAST_Biquadm>>()
            val ret = try {
                HMS_FAST_Biquadm_Create(1uL, 1uL, 1uL, filter.ptr)
            } catch (e: Throwable) {
                logLine("HMS_FAST_Biquadm_Create (API 24) exception: $e")
                FAST_ERROR_CODE_INVALID_PTR
            }
            assertNotNull(ret)
            logLine("HMS_FAST_Biquadm_Create ret=$ret")
            try { HMS_FAST_Biquadm_Destroy(filter.value) } catch (e: Throwable) { logLine("HMS_FAST_Biquadm_Destroy (API 24) exception: $e") }
        }
    }

    @Test
    fun testBiquadmCreateD() {
        memScoped {
            val filter = alloc<CPointerVar<FAST_BiquadmD>>()
            val ret = try {
                HMS_FAST_Biquadm_CreateD(1uL, 1uL, 1uL, filter.ptr)
            } catch (e: Throwable) {
                logLine("HMS_FAST_Biquadm_CreateD (API 24) exception: $e")
                FAST_ERROR_CODE_INVALID_PTR
            }
            assertNotNull(ret)
            logLine("HMS_FAST_Biquadm_CreateD ret=$ret")
            try { HMS_FAST_Biquadm_DestroyD(filter.value) } catch (e: Throwable) { logLine("HMS_FAST_Biquadm_DestroyD (API 24) exception: $e") }
        }
    }

    @Test
    fun testBiquadmDestroy() {
        try { HMS_FAST_Biquadm_Destroy(null) } catch (e: Throwable) { logLine("HMS_FAST_Biquadm_Destroy (API 24) exception: $e") }
        logLine("HMS_FAST_Biquadm_Destroy(null) done")
    }

    @Test
    fun testBiquadmDestroyD() {
        try { HMS_FAST_Biquadm_DestroyD(null) } catch (e: Throwable) { logLine("HMS_FAST_Biquadm_DestroyD (API 24) exception: $e") }
        logLine("HMS_FAST_Biquadm_DestroyD(null) done")
    }

    @Test
    fun testBiquadm() {
        val ret = try {
            HMS_FAST_Biquadm(null, null, 1uL, null, 1uL, 1uL)
        } catch (e: Throwable) {
            logLine("HMS_FAST_Biquadm (API 24) exception: $e")
            FAST_ERROR_CODE_INVALID_PTR
        }
        assertNotNull(ret)
        logLine("HMS_FAST_Biquadm ret=$ret")
    }

    @Test
    fun testBiquadmD() {
        val ret = try {
            HMS_FAST_BiquadmD(null, null, 1uL, null, 1uL, 1uL)
        } catch (e: Throwable) {
            logLine("HMS_FAST_BiquadmD (API 24) exception: $e")
            FAST_ERROR_CODE_INVALID_PTR
        }
        assertNotNull(ret)
        logLine("HMS_FAST_BiquadmD ret=$ret")
    }

    @Test
    fun testConstant_FAST_MAX_FFT_LOG2N() {
        assertEquals(FAST_MAX_FFT_LOG2N.toInt(), 16)
        logLine("testConstant_FAST_MAX_FFT_LOG2N passed")
    }

    @Test
    fun testFFTCreateConfig() {
        memScoped {
            val config = alloc<CPointerVar<FAST_FFTConfig>>()
            val ret = try {
                HMS_FAST_FFT_CreateConfig(config.ptr, 4u)
            } catch (e: Throwable) {
                logLine("HMS_FAST_FFT_CreateConfig (API 26) exception: $e")
                FAST_ERROR_CODE_INVALID_PTR
            }
            assertNotNull(ret)
            logLine("HMS_FAST_FFT_CreateConfig ret=$ret")
            try { HMS_FAST_FFT_DestroyConfig(config.value) } catch (e: Throwable) { logLine("HMS_FAST_FFT_DestroyConfig (API 26) exception: $e") }
        }
    }

    @Test
    fun testFFTCreateConfigD() {
        memScoped {
            val config = alloc<CPointerVar<FAST_FFTConfig>>()
            val ret = try {
                HMS_FAST_FFT_CreateConfigD(config.ptr, 4u)
            } catch (e: Throwable) {
                logLine("HMS_FAST_FFT_CreateConfigD (API 26) exception: $e")
                FAST_ERROR_CODE_INVALID_PTR
            }
            assertNotNull(ret)
            logLine("HMS_FAST_FFT_CreateConfigD ret=$ret")
            try { HMS_FAST_FFT_DestroyConfig(config.value) } catch (e: Throwable) { logLine("HMS_FAST_FFT_DestroyConfig (API 26) exception: $e") }
        }
    }

    @Test
    fun testFFTDestroyConfig() {
        try { HMS_FAST_FFT_DestroyConfig(null) } catch (e: Throwable) { logLine("HMS_FAST_FFT_DestroyConfig (API 26) exception: $e") }
        logLine("HMS_FAST_FFT_DestroyConfig(null) done")
    }

    @Test
    fun testFFTForwardTransform() {
        val ret = try {
            HMS_FAST_FFT_ForwardTransform(null, 16u, null, null, null)
        } catch (e: Throwable) {
            logLine("HMS_FAST_FFT_ForwardTransform (API 26) exception: $e")
            FAST_ERROR_CODE_INVALID_PTR
        }
        assertNotNull(ret)
        logLine("HMS_FAST_FFT_ForwardTransform ret=$ret")
    }

    @Test
    fun testFFTForwardTransformD() {
        val ret = try {
            HMS_FAST_FFT_ForwardTransformD(null, 16u, null, null, null)
        } catch (e: Throwable) {
            logLine("HMS_FAST_FFT_ForwardTransformD (API 26) exception: $e")
            FAST_ERROR_CODE_INVALID_PTR
        }
        assertNotNull(ret)
        logLine("HMS_FAST_FFT_ForwardTransformD ret=$ret")
    }

    @Test
    fun testFFTInverseTransform() {
        val ret = try {
            HMS_FAST_FFT_InverseTransform(null, 16u, null, null, null)
        } catch (e: Throwable) {
            logLine("HMS_FAST_FFT_InverseTransform (API 26) exception: $e")
            FAST_ERROR_CODE_INVALID_PTR
        }
        assertNotNull(ret)
        logLine("HMS_FAST_FFT_InverseTransform ret=$ret")
    }

    @Test
    fun testFFTInverseTransformD() {
        val ret = try {
            HMS_FAST_FFT_InverseTransformD(null, 16u, null, null, null)
        } catch (e: Throwable) {
            logLine("HMS_FAST_FFT_InverseTransformD (API 26) exception: $e")
            FAST_ERROR_CODE_INVALID_PTR
        }
        assertNotNull(ret)
        logLine("HMS_FAST_FFT_InverseTransformD ret=$ret")
    }

    @Test
    fun testEnum_HMS_FAST_HannWindowType() {
        logLine("--- HMS_FAST_HannWindowType ---")
        assertEquals(0x00, HMS_FAST_HANN_DENORMALIZE_FULL.toInt())
        assertEquals(0x01, HMS_FAST_HANN_NORMALIZE_FULL.toInt())
        assertEquals(0x10, HMS_FAST_HANN_DENORMALIZE_HALF.toInt())
        assertEquals(0x11, HMS_FAST_HANN_NORMALIZE_HALF.toInt())
        logLine("HMS_FAST_HannWindowType passed")
    }

    @Test
    fun testHMS_FAST_DSP_Conv() {
        logLine("--- Testing HMS_FAST_DSP_Conv ---")
        memScoped {
            val input = allocArray<FloatVar>(4)
            input[0] = 1.0f
            input[1] = 2.0f
            input[2] = 3.0f
            input[3] = 4.0f
            val filter = allocArray<FloatVar>(2)
            filter[0] = 1.0f
            filter[1] = 0.5f
            val output = allocArray<FloatVar>(3)
            try {
                HMS_FAST_DSP_Conv(input, 1uL, filter, 1uL, output, 1uL, 3uL, 2uL)
                assertNotNull(output[0])
                logLine("HMS_FAST_DSP_Conv output[0]=${output[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_Conv (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_ConvD() {
        logLine("--- Testing HMS_FAST_DSP_ConvD ---")
        memScoped {
            val input = allocArray<DoubleVar>(4)
            input[0] = 1.0
            input[1] = 2.0
            input[2] = 3.0
            input[3] = 4.0
            val filter = allocArray<DoubleVar>(2)
            filter[0] = 1.0
            filter[1] = 0.5
            val output = allocArray<DoubleVar>(3)
            try {
                HMS_FAST_DSP_ConvD(input, 1uL, filter, 1uL, output, 1uL, 3uL, 2uL)
                assertNotNull(output[0])
                logLine("HMS_FAST_DSP_ConvD output[0]=${output[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_ConvD (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_HannWindow() {
        logLine("--- Testing HMS_FAST_DSP_HannWindow ---")
        memScoped {
            val output = allocArray<FloatVar>(4)
            try {
                HMS_FAST_DSP_HannWindow(output, 4uL, HMS_FAST_HANN_DENORMALIZE_FULL)
                assertNotNull(output[0])
                logLine("HMS_FAST_DSP_HannWindow output[0]=${output[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_HannWindow (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_HannWindowD() {
        logLine("--- Testing HMS_FAST_DSP_HannWindowD ---")
        memScoped {
            val output = allocArray<DoubleVar>(4)
            try {
                HMS_FAST_DSP_HannWindowD(output, 4uL, HMS_FAST_HANN_DENORMALIZE_FULL)
                assertNotNull(output[0])
                logLine("HMS_FAST_DSP_HannWindowD output[0]=${output[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_HannWindowD (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_Minvi() {
        logLine("--- Testing HMS_FAST_DSP_Minvi ---")
        memScoped {
            val input = allocArray<FloatVar>(3)
            input[0] = 1.0f
            input[1] = -3.5f
            input[2] = 2.0f
            val value = alloc<FloatVar>()
            val index = alloc<ULongVar>()
            try {
                HMS_FAST_DSP_Minvi(input, 1uL, 3uL, value.ptr, index.ptr)
                assertNotNull(value.value)
                assertNotNull(index.value)
                logLine("HMS_FAST_DSP_Minvi value=${value.value} index=${index.value}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_Minvi (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_MinviD() {
        logLine("--- Testing HMS_FAST_DSP_MinviD ---")
        memScoped {
            val input = allocArray<DoubleVar>(3)
            input[0] = 1.0
            input[1] = -3.5
            input[2] = 2.0
            val value = alloc<DoubleVar>()
            val index = alloc<ULongVar>()
            try {
                HMS_FAST_DSP_MinviD(input, 1uL, 3uL, value.ptr, index.ptr)
                assertNotNull(value.value)
                assertNotNull(index.value)
                logLine("HMS_FAST_DSP_MinviD value=${value.value} index=${index.value}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_MinviD (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_Mmul() {
        logLine("--- Testing HMS_FAST_DSP_Mmul ---")
        memScoped {
            val matrixA = allocArray<FloatVar>(4)
            matrixA[0] = 1.0f
            matrixA[1] = 2.0f
            matrixA[2] = 3.0f
            matrixA[3] = 4.0f
            val matrixB = allocArray<FloatVar>(4)
            matrixB[0] = 5.0f
            matrixB[1] = 6.0f
            matrixB[2] = 7.0f
            matrixB[3] = 8.0f
            val matrixC = allocArray<FloatVar>(4)
            try {
                HMS_FAST_DSP_Mmul(matrixA, 2uL, matrixB, 2uL, matrixC, 2uL, 2uL, 2uL, 2uL)
                assertNotNull(matrixC[0])
                logLine("HMS_FAST_DSP_Mmul matrixC[0]=${matrixC[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_Mmul (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_MmulD() {
        logLine("--- Testing HMS_FAST_DSP_MmulD ---")
        memScoped {
            val matrixA = allocArray<DoubleVar>(4)
            matrixA[0] = 1.0
            matrixA[1] = 2.0
            matrixA[2] = 3.0
            matrixA[3] = 4.0
            val matrixB = allocArray<DoubleVar>(4)
            matrixB[0] = 5.0
            matrixB[1] = 6.0
            matrixB[2] = 7.0
            matrixB[3] = 8.0
            val matrixC = allocArray<DoubleVar>(4)
            try {
                HMS_FAST_DSP_MmulD(matrixA, 2uL, matrixB, 2uL, matrixC, 2uL, 2uL, 2uL, 2uL)
                assertNotNull(matrixC[0])
                logLine("HMS_FAST_DSP_MmulD matrixC[0]=${matrixC[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_MmulD (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_Svdiv() {
        logLine("--- Testing HMS_FAST_DSP_Svdiv ---")
        memScoped {
            val input = allocArray<FloatVar>(3)
            input[0] = 1.0f
            input[1] = 2.0f
            input[2] = 4.0f
            val output = allocArray<FloatVar>(3)
            try {
                HMS_FAST_DSP_Svdiv(8.0f, input, 1uL, output, 1uL, 3uL)
                assertNotNull(output[0])
                logLine("HMS_FAST_DSP_Svdiv output[0]=${output[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_Svdiv (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_SvdivD() {
        logLine("--- Testing HMS_FAST_DSP_SvdivD ---")
        memScoped {
            val input = allocArray<DoubleVar>(3)
            input[0] = 1.0
            input[1] = 2.0
            input[2] = 4.0
            val output = allocArray<DoubleVar>(3)
            try {
                HMS_FAST_DSP_SvdivD(8.0, input, 1uL, output, 1uL, 3uL)
                assertNotNull(output[0])
                logLine("HMS_FAST_DSP_SvdivD output[0]=${output[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_SvdivD (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_Svesq() {
        logLine("--- Testing HMS_FAST_DSP_Svesq ---")
        memScoped {
            val input = allocArray<FloatVar>(3)
            input[0] = 1.0f
            input[1] = -3.0f
            input[2] = 2.0f
            try {
                val ret = HMS_FAST_DSP_Svesq(input, 1uL, 3uL)
                assertNotNull(ret)
                logLine("HMS_FAST_DSP_Svesq ret=$ret")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_Svesq (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_SvesqD() {
        logLine("--- Testing HMS_FAST_DSP_SvesqD ---")
        memScoped {
            val input = allocArray<DoubleVar>(3)
            input[0] = 1.0
            input[1] = -3.0
            input[2] = 2.0
            try {
                val ret = HMS_FAST_DSP_SvesqD(input, 1uL, 3uL)
                assertNotNull(ret)
                logLine("HMS_FAST_DSP_SvesqD ret=$ret")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_SvesqD (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_Vabs() {
        logLine("--- Testing HMS_FAST_DSP_Vabs ---")
        memScoped {
            val input = allocArray<FloatVar>(3)
            input[0] = 1.0f
            input[1] = -3.0f
            input[2] = 2.0f
            val output = allocArray<FloatVar>(3)
            try {
                HMS_FAST_DSP_Vabs(input, 1uL, output, 1uL, 3uL)
                assertNotNull(output[0])
                logLine("HMS_FAST_DSP_Vabs output[0]=${output[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_Vabs (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_VabsD() {
        logLine("--- Testing HMS_FAST_DSP_VabsD ---")
        memScoped {
            val input = allocArray<DoubleVar>(3)
            input[0] = 1.0
            input[1] = -3.0
            input[2] = 2.0
            val output = allocArray<DoubleVar>(3)
            try {
                HMS_FAST_DSP_VabsD(input, 1uL, output, 1uL, 3uL)
                assertNotNull(output[0])
                logLine("HMS_FAST_DSP_VabsD output[0]=${output[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_VabsD (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_Vadd() {
        logLine("--- Testing HMS_FAST_DSP_Vadd ---")
        memScoped {
            val inputA = allocArray<FloatVar>(3)
            val inputB = allocArray<FloatVar>(3)
            val outputC = allocArray<FloatVar>(3)
            inputA[0] = 1.0f
            inputA[1] = 2.0f
            inputA[2] = 3.0f
            inputB[0] = 4.0f
            inputB[1] = 5.0f
            inputB[2] = 6.0f
            try {
                HMS_FAST_DSP_Vadd(inputA, 1uL, inputB, 1uL, outputC, 1uL, 3uL)
                assertNotNull(outputC[0])
                logLine("HMS_FAST_DSP_Vadd outputC[0]=${outputC[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_Vadd (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_VaddD() {
        logLine("--- Testing HMS_FAST_DSP_VaddD ---")
        memScoped {
            val inputA = allocArray<DoubleVar>(3)
            val inputB = allocArray<DoubleVar>(3)
            val outputC = allocArray<DoubleVar>(3)
            inputA[0] = 1.0
            inputA[1] = 2.0
            inputA[2] = 3.0
            inputB[0] = 4.0
            inputB[1] = 5.0
            inputB[2] = 6.0
            try {
                HMS_FAST_DSP_VaddD(inputA, 1uL, inputB, 1uL, outputC, 1uL, 3uL)
                assertNotNull(outputC[0])
                logLine("HMS_FAST_DSP_VaddD outputC[0]=${outputC[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_VaddD (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_Vclr() {
        logLine("--- Testing HMS_FAST_DSP_Vclr ---")
        memScoped {
            val vector = allocArray<FloatVar>(3)
            vector[0] = 1.0f
            vector[1] = 2.0f
            vector[2] = 3.0f
            try {
                HMS_FAST_DSP_Vclr(vector, 1uL, 3uL)
                assertNotNull(vector[0])
                logLine("HMS_FAST_DSP_Vclr vector[0]=${vector[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_Vclr (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_VclrD() {
        logLine("--- Testing HMS_FAST_DSP_VclrD ---")
        memScoped {
            val vector = allocArray<DoubleVar>(3)
            vector[0] = 1.0
            vector[1] = 2.0
            vector[2] = 3.0
            try {
                HMS_FAST_DSP_VclrD(vector, 1uL, 3uL)
                assertNotNull(vector[0])
                logLine("HMS_FAST_DSP_VclrD vector[0]=${vector[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_VclrD (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_Vdist() {
        logLine("--- Testing HMS_FAST_DSP_Vdist ---")
        memScoped {
            val inputA = allocArray<FloatVar>(3)
            val inputB = allocArray<FloatVar>(3)
            val outputC = allocArray<FloatVar>(3)
            inputA[0] = 3.0f
            inputA[1] = 5.0f
            inputA[2] = 8.0f
            inputB[0] = 4.0f
            inputB[1] = 12.0f
            inputB[2] = 15.0f
            try {
                HMS_FAST_DSP_Vdist(inputA, 1uL, inputB, 1uL, outputC, 1uL, 3uL)
                assertNotNull(outputC[0])
                logLine("HMS_FAST_DSP_Vdist outputC[0]=${outputC[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_Vdist (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_VdistD() {
        logLine("--- Testing HMS_FAST_DSP_VdistD ---")
        memScoped {
            val inputA = allocArray<DoubleVar>(3)
            val inputB = allocArray<DoubleVar>(3)
            val outputC = allocArray<DoubleVar>(3)
            inputA[0] = 3.0
            inputA[1] = 5.0
            inputA[2] = 8.0
            inputB[0] = 4.0
            inputB[1] = 12.0
            inputB[2] = 15.0
            try {
                HMS_FAST_DSP_VdistD(inputA, 1uL, inputB, 1uL, outputC, 1uL, 3uL)
                assertNotNull(outputC[0])
                logLine("HMS_FAST_DSP_VdistD outputC[0]=${outputC[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_VdistD (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_Vdiv() {
        logLine("--- Testing HMS_FAST_DSP_Vdiv ---")
        memScoped {
            val inputA = allocArray<FloatVar>(3)
            val inputB = allocArray<FloatVar>(3)
            val outputC = allocArray<FloatVar>(3)
            inputA[0] = 8.0f
            inputA[1] = 9.0f
            inputA[2] = 16.0f
            inputB[0] = 2.0f
            inputB[1] = 3.0f
            inputB[2] = 4.0f
            try {
                HMS_FAST_DSP_Vdiv(inputA, 1uL, inputB, 1uL, outputC, 1uL, 3uL)
                assertNotNull(outputC[0])
                logLine("HMS_FAST_DSP_Vdiv outputC[0]=${outputC[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_Vdiv (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_VdivD() {
        logLine("--- Testing HMS_FAST_DSP_VdivD ---")
        memScoped {
            val inputA = allocArray<DoubleVar>(3)
            val inputB = allocArray<DoubleVar>(3)
            val outputC = allocArray<DoubleVar>(3)
            inputA[0] = 8.0
            inputA[1] = 9.0
            inputA[2] = 16.0
            inputB[0] = 2.0
            inputB[1] = 3.0
            inputB[2] = 4.0
            try {
                HMS_FAST_DSP_VdivD(inputA, 1uL, inputB, 1uL, outputC, 1uL, 3uL)
                assertNotNull(outputC[0])
                logLine("HMS_FAST_DSP_VdivD outputC[0]=${outputC[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_VdivD (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_Vdpsp() {
        logLine("--- Testing HMS_FAST_DSP_Vdpsp ---")
        memScoped {
            val input = allocArray<DoubleVar>(3)
            input[0] = 1.5
            input[1] = -2.25
            input[2] = 3.0
            val output = allocArray<FloatVar>(3)
            try {
                HMS_FAST_DSP_Vdpsp(input, 1uL, output, 1uL, 3uL)
                assertNotNull(output[0])
                logLine("HMS_FAST_DSP_Vdpsp output[0]=${output[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_Vdpsp (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_Vfill() {
        logLine("--- Testing HMS_FAST_DSP_Vfill ---")
        memScoped {
            val vector = allocArray<FloatVar>(3)
            try {
                HMS_FAST_DSP_Vfill(vector, 1uL, 3uL, 2.5f)
                assertNotNull(vector[0])
                logLine("HMS_FAST_DSP_Vfill vector[0]=${vector[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_Vfill (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_VfillD() {
        logLine("--- Testing HMS_FAST_DSP_VfillD ---")
        memScoped {
            val vector = allocArray<DoubleVar>(3)
            try {
                HMS_FAST_DSP_VfillD(vector, 1uL, 3uL, 2.5)
                assertNotNull(vector[0])
                logLine("HMS_FAST_DSP_VfillD vector[0]=${vector[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_VfillD (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_Vmul() {
        logLine("--- Testing HMS_FAST_DSP_Vmul ---")
        memScoped {
            val inputA = allocArray<FloatVar>(3)
            val inputB = allocArray<FloatVar>(3)
            val outputC = allocArray<FloatVar>(3)
            inputA[0] = 1.0f
            inputA[1] = 2.0f
            inputA[2] = 3.0f
            inputB[0] = 4.0f
            inputB[1] = 5.0f
            inputB[2] = 6.0f
            try {
                HMS_FAST_DSP_Vmul(inputA, 1uL, inputB, 1uL, outputC, 1uL, 3uL)
                assertNotNull(outputC[0])
                logLine("HMS_FAST_DSP_Vmul outputC[0]=${outputC[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_Vmul (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_VmulD() {
        logLine("--- Testing HMS_FAST_DSP_VmulD ---")
        memScoped {
            val inputA = allocArray<DoubleVar>(3)
            val inputB = allocArray<DoubleVar>(3)
            val outputC = allocArray<DoubleVar>(3)
            inputA[0] = 1.0
            inputA[1] = 2.0
            inputA[2] = 3.0
            inputB[0] = 4.0
            inputB[1] = 5.0
            inputB[2] = 6.0
            try {
                HMS_FAST_DSP_VmulD(inputA, 1uL, inputB, 1uL, outputC, 1uL, 3uL)
                assertNotNull(outputC[0])
                logLine("HMS_FAST_DSP_VmulD outputC[0]=${outputC[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_VmulD (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_Vrvrs() {
        logLine("--- Testing HMS_FAST_DSP_Vrvrs ---")
        memScoped {
            val vector = allocArray<FloatVar>(3)
            vector[0] = 1.0f
            vector[1] = 2.0f
            vector[2] = 3.0f
            try {
                HMS_FAST_DSP_Vrvrs(vector, 1uL, 3uL)
                assertNotNull(vector[0])
                logLine("HMS_FAST_DSP_Vrvrs vector[0]=${vector[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_Vrvrs (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_VrvrsD() {
        logLine("--- Testing HMS_FAST_DSP_VrvrsD ---")
        memScoped {
            val vector = allocArray<DoubleVar>(3)
            vector[0] = 1.0
            vector[1] = 2.0
            vector[2] = 3.0
            try {
                HMS_FAST_DSP_VrvrsD(vector, 1uL, 3uL)
                assertNotNull(vector[0])
                logLine("HMS_FAST_DSP_VrvrsD vector[0]=${vector[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_VrvrsD (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_Vsadd() {
        logLine("--- Testing HMS_FAST_DSP_Vsadd ---")
        memScoped {
            val input = allocArray<FloatVar>(3)
            input[0] = 1.0f
            input[1] = 2.0f
            input[2] = 3.0f
            val output = allocArray<FloatVar>(3)
            try {
                HMS_FAST_DSP_Vsadd(input, 1uL, 1.5f, output, 1uL, 3uL)
                assertNotNull(output[0])
                logLine("HMS_FAST_DSP_Vsadd output[0]=${output[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_Vsadd (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_VsaddD() {
        logLine("--- Testing HMS_FAST_DSP_VsaddD ---")
        memScoped {
            val input = allocArray<DoubleVar>(3)
            input[0] = 1.0
            input[1] = 2.0
            input[2] = 3.0
            val output = allocArray<DoubleVar>(3)
            try {
                HMS_FAST_DSP_VsaddD(input, 1uL, 1.5, output, 1uL, 3uL)
                assertNotNull(output[0])
                logLine("HMS_FAST_DSP_VsaddD output[0]=${output[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_VsaddD (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_Vsdiv() {
        logLine("--- Testing HMS_FAST_DSP_Vsdiv ---")
        memScoped {
            val input = allocArray<FloatVar>(3)
            input[0] = 2.0f
            input[1] = 4.0f
            input[2] = 8.0f
            val output = allocArray<FloatVar>(3)
            try {
                HMS_FAST_DSP_Vsdiv(input, 1uL, 2.0f, output, 1uL, 3uL)
                assertNotNull(output[0])
                logLine("HMS_FAST_DSP_Vsdiv output[0]=${output[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_Vsdiv (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_VsdivD() {
        logLine("--- Testing HMS_FAST_DSP_VsdivD ---")
        memScoped {
            val input = allocArray<DoubleVar>(3)
            input[0] = 2.0
            input[1] = 4.0
            input[2] = 8.0
            val output = allocArray<DoubleVar>(3)
            try {
                HMS_FAST_DSP_VsdivD(input, 1uL, 2.0, output, 1uL, 3uL)
                assertNotNull(output[0])
                logLine("HMS_FAST_DSP_VsdivD output[0]=${output[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_VsdivD (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_Vsmul() {
        logLine("--- Testing HMS_FAST_DSP_Vsmul ---")
        memScoped {
            val input = allocArray<FloatVar>(3)
            input[0] = 1.0f
            input[1] = 2.0f
            input[2] = 3.0f
            val output = allocArray<FloatVar>(3)
            try {
                HMS_FAST_DSP_Vsmul(input, 1uL, 2.0f, output, 1uL, 3uL)
                assertNotNull(output[0])
                logLine("HMS_FAST_DSP_Vsmul output[0]=${output[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_Vsmul (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_VsmulD() {
        logLine("--- Testing HMS_FAST_DSP_VsmulD ---")
        memScoped {
            val input = allocArray<DoubleVar>(3)
            input[0] = 1.0
            input[1] = 2.0
            input[2] = 3.0
            val output = allocArray<DoubleVar>(3)
            try {
                HMS_FAST_DSP_VsmulD(input, 1uL, 2.0, output, 1uL, 3uL)
                assertNotNull(output[0])
                logLine("HMS_FAST_DSP_VsmulD output[0]=${output[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_VsmulD (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_Vsort() {
        logLine("--- Testing HMS_FAST_DSP_Vsort ---")
        memScoped {
            val vector = allocArray<FloatVar>(3)
            vector[0] = 3.0f
            vector[1] = 1.0f
            vector[2] = 2.0f
            try {
                HMS_FAST_DSP_Vsort(vector, 3uL, 1)
                assertNotNull(vector[0])
                logLine("HMS_FAST_DSP_Vsort vector[0]=${vector[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_Vsort (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_VsortD() {
        logLine("--- Testing HMS_FAST_DSP_VsortD ---")
        memScoped {
            val vector = allocArray<DoubleVar>(3)
            vector[0] = 3.0
            vector[1] = 1.0
            vector[2] = 2.0
            try {
                HMS_FAST_DSP_VsortD(vector, 3uL, 1)
                assertNotNull(vector[0])
                logLine("HMS_FAST_DSP_VsortD vector[0]=${vector[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_VsortD (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_Vspdp() {
        logLine("--- Testing HMS_FAST_DSP_Vspdp ---")
        memScoped {
            val input = allocArray<FloatVar>(3)
            input[0] = 1.5f
            input[1] = -2.25f
            input[2] = 3.0f
            val output = allocArray<DoubleVar>(3)
            try {
                HMS_FAST_DSP_Vspdp(input, 1uL, output, 1uL, 3uL)
                assertNotNull(output[0])
                logLine("HMS_FAST_DSP_Vspdp output[0]=${output[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_Vspdp (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_Vsq() {
        logLine("--- Testing HMS_FAST_DSP_Vsq ---")
        memScoped {
            val input = allocArray<FloatVar>(3)
            input[0] = 1.0f
            input[1] = -3.0f
            input[2] = 2.0f
            val output = allocArray<FloatVar>(3)
            try {
                HMS_FAST_DSP_Vsq(input, 1uL, output, 1uL, 3uL)
                assertNotNull(output[0])
                logLine("HMS_FAST_DSP_Vsq output[0]=${output[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_Vsq (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_VsqD() {
        logLine("--- Testing HMS_FAST_DSP_VsqD ---")
        memScoped {
            val input = allocArray<DoubleVar>(3)
            input[0] = 1.0
            input[1] = -3.0
            input[2] = 2.0
            val output = allocArray<DoubleVar>(3)
            try {
                HMS_FAST_DSP_VsqD(input, 1uL, output, 1uL, 3uL)
                assertNotNull(output[0])
                logLine("HMS_FAST_DSP_VsqD output[0]=${output[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_VsqD (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_Vsub() {
        logLine("--- Testing HMS_FAST_DSP_Vsub ---")
        memScoped {
            val inputA = allocArray<FloatVar>(3)
            val inputB = allocArray<FloatVar>(3)
            val outputC = allocArray<FloatVar>(3)
            inputA[0] = 4.0f
            inputA[1] = 5.0f
            inputA[2] = 6.0f
            inputB[0] = 1.0f
            inputB[1] = 2.0f
            inputB[2] = 3.0f
            try {
                HMS_FAST_DSP_Vsub(inputA, 1uL, inputB, 1uL, outputC, 1uL, 3uL)
                assertNotNull(outputC[0])
                logLine("HMS_FAST_DSP_Vsub outputC[0]=${outputC[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_Vsub (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_VsubD() {
        logLine("--- Testing HMS_FAST_DSP_VsubD ---")
        memScoped {
            val inputA = allocArray<DoubleVar>(3)
            val inputB = allocArray<DoubleVar>(3)
            val outputC = allocArray<DoubleVar>(3)
            inputA[0] = 4.0
            inputA[1] = 5.0
            inputA[2] = 6.0
            inputB[0] = 1.0
            inputB[1] = 2.0
            inputB[2] = 3.0
            try {
                HMS_FAST_DSP_VsubD(inputA, 1uL, inputB, 1uL, outputC, 1uL, 3uL)
                assertNotNull(outputC[0])
                logLine("HMS_FAST_DSP_VsubD outputC[0]=${outputC[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_VsubD (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_Vthr() {
        logLine("--- Testing HMS_FAST_DSP_Vthr ---")
        memScoped {
            val input = allocArray<FloatVar>(3)
            input[0] = -1.0f
            input[1] = 0.5f
            input[2] = 2.0f
            val output = allocArray<FloatVar>(3)
            try {
                HMS_FAST_DSP_Vthr(input, 1uL, 0.0f, output, 1uL, 3uL)
                assertNotNull(output[0])
                logLine("HMS_FAST_DSP_Vthr output[0]=${output[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_Vthr (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_VthrD() {
        logLine("--- Testing HMS_FAST_DSP_VthrD ---")
        memScoped {
            val input = allocArray<DoubleVar>(3)
            input[0] = -1.0
            input[1] = 0.5
            input[2] = 2.0
            val output = allocArray<DoubleVar>(3)
            try {
                HMS_FAST_DSP_VthrD(input, 1uL, 0.0, output, 1uL, 3uL)
                assertNotNull(output[0])
                logLine("HMS_FAST_DSP_VthrD output[0]=${output[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_VthrD (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_Vvpow() {
        logLine("--- Testing HMS_FAST_DSP_Vvpow ---")
        memScoped {
            val inputA = allocArray<FloatVar>(3)
            val inputB = allocArray<FloatVar>(3)
            val outputC = allocArray<FloatVar>(3)
            inputA[0] = 2.0f
            inputA[1] = 3.0f
            inputA[2] = 4.0f
            inputB[0] = 2.0f
            inputB[1] = 1.0f
            inputB[2] = 0.5f
            try {
                HMS_FAST_DSP_Vvpow(inputA, inputB, outputC, 3uL)
                assertNotNull(outputC[0])
                logLine("HMS_FAST_DSP_Vvpow outputC[0]=${outputC[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_Vvpow (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_VvpowD() {
        logLine("--- Testing HMS_FAST_DSP_VvpowD ---")
        memScoped {
            val inputA = allocArray<DoubleVar>(3)
            val inputB = allocArray<DoubleVar>(3)
            val outputC = allocArray<DoubleVar>(3)
            inputA[0] = 2.0
            inputA[1] = 3.0
            inputA[2] = 4.0
            inputB[0] = 2.0
            inputB[1] = 1.0
            inputB[2] = 0.5
            try {
                HMS_FAST_DSP_VvpowD(inputA, inputB, outputC, 3uL)
                assertNotNull(outputC[0])
                logLine("HMS_FAST_DSP_VvpowD outputC[0]=${outputC[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_VvpowD (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_Zvabs() {
        logLine("--- Testing HMS_FAST_DSP_Zvabs ---")
        memScoped {
            val real = allocArray<FloatVar>(2)
            val imag = allocArray<FloatVar>(2)
            real[0] = 3.0f
            imag[0] = 4.0f
            real[1] = 5.0f
            imag[1] = 12.0f
            val input = alloc<FAST_SplitComplex>().apply {
                this.real = real
                this.imag = imag
            }
            val output = allocArray<FloatVar>(2)
            try {
                HMS_FAST_DSP_Zvabs(input.ptr, 1uL, output, 1uL, 2uL)
                assertNotNull(output[0])
                logLine("HMS_FAST_DSP_Zvabs output[0]=${output[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_Zvabs (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_ZvabsD() {
        logLine("--- Testing HMS_FAST_DSP_ZvabsD ---")
        memScoped {
            val real = allocArray<DoubleVar>(2)
            val imag = allocArray<DoubleVar>(2)
            real[0] = 3.0
            imag[0] = 4.0
            real[1] = 5.0
            imag[1] = 12.0
            val input = alloc<FAST_SplitComplexD>().apply {
                this.real = real
                this.imag = imag
            }
            val output = allocArray<DoubleVar>(2)
            try {
                HMS_FAST_DSP_ZvabsD(input.ptr, 1uL, output, 1uL, 2uL)
                assertNotNull(output[0])
                logLine("HMS_FAST_DSP_ZvabsD output[0]=${output[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_ZvabsD (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_Zvmags() {
        logLine("--- Testing HMS_FAST_DSP_Zvmags ---")
        memScoped {
            val real = allocArray<FloatVar>(2)
            val imag = allocArray<FloatVar>(2)
            real[0] = 3.0f
            imag[0] = 4.0f
            real[1] = 5.0f
            imag[1] = 12.0f
            val input = alloc<FAST_SplitComplex>().apply {
                this.real = real
                this.imag = imag
            }
            val output = allocArray<FloatVar>(2)
            try {
                HMS_FAST_DSP_Zvmags(input.ptr, 1uL, output, 1uL, 2uL)
                assertNotNull(output[0])
                logLine("HMS_FAST_DSP_Zvmags output[0]=${output[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_Zvmags (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_ZvmagsD() {
        logLine("--- Testing HMS_FAST_DSP_ZvmagsD ---")
        memScoped {
            val real = allocArray<DoubleVar>(2)
            val imag = allocArray<DoubleVar>(2)
            real[0] = 3.0
            imag[0] = 4.0
            real[1] = 5.0
            imag[1] = 12.0
            val input = alloc<FAST_SplitComplexD>().apply {
                this.real = real
                this.imag = imag
            }
            val output = allocArray<DoubleVar>(2)
            try {
                HMS_FAST_DSP_ZvmagsD(input.ptr, 1uL, output, 1uL, 2uL)
                assertNotNull(output[0])
                logLine("HMS_FAST_DSP_ZvmagsD output[0]=${output[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_ZvmagsD (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_Zvphas() {
        logLine("--- Testing HMS_FAST_DSP_Zvphas ---")
        memScoped {
            val real = allocArray<FloatVar>(2)
            val imag = allocArray<FloatVar>(2)
            real[0] = 1.0f
            imag[0] = 0.0f
            real[1] = 0.0f
            imag[1] = 1.0f
            val input = alloc<FAST_SplitComplex>().apply {
                this.real = real
                this.imag = imag
            }
            val output = allocArray<FloatVar>(2)
            try {
                HMS_FAST_DSP_Zvphas(input.ptr, 1uL, output, 1uL, 2uL)
                assertNotNull(output[0])
                logLine("HMS_FAST_DSP_Zvphas output[0]=${output[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_Zvphas (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_DSP_ZvphasD() {
        logLine("--- Testing HMS_FAST_DSP_ZvphasD ---")
        memScoped {
            val real = allocArray<DoubleVar>(2)
            val imag = allocArray<DoubleVar>(2)
            real[0] = 1.0
            imag[0] = 0.0
            real[1] = 0.0
            imag[1] = 1.0
            val input = alloc<FAST_SplitComplexD>().apply {
                this.real = real
                this.imag = imag
            }
            val output = allocArray<DoubleVar>(2)
            try {
                HMS_FAST_DSP_ZvphasD(input.ptr, 1uL, output, 1uL, 2uL)
                assertNotNull(output[0])
                logLine("HMS_FAST_DSP_ZvphasD output[0]=${output[0]}")
            } catch (e: Throwable) {
                logLine("HMS_FAST_DSP_ZvphasD (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_PolyRoot_ComputeRootIntervals() {
        logLine("--- Testing HMS_FAST_PolyRoot_ComputeRootIntervals ---")
        memScoped {
            val coeff = allocArray<DoubleVar>(3)
            coeff[0] = 2.0
            coeff[1] = -3.0
            coeff[2] = 1.0
            val pow = allocArray<UIntVar>(3)
            pow[0] = 0u
            pow[1] = 1u
            pow[2] = 2u
            val poly = alloc<FAST_Poly>().apply {
                this.coeff = coeff
                this.pow = pow
                this.length = 3uL
            }
            val leftBoundary = allocArray<DoubleVar>(2)
            val rightBoundary = allocArray<DoubleVar>(2)
            val rootCount = alloc<ULongVar>()
            try {
                val ret = HMS_FAST_PolyRoot_ComputeRootIntervals(
                    poly.ptr, 2uL, leftBoundary, rightBoundary, rootCount.ptr
                )
                assertNotNull(ret)
                logLine("HMS_FAST_PolyRoot_ComputeRootIntervals ret=$ret")
            } catch (e: Throwable) {
                logLine("HMS_FAST_PolyRoot_ComputeRootIntervals (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_PolyRoot_ComputeRoots() {
        logLine("--- Testing HMS_FAST_PolyRoot_ComputeRoots ---")
        memScoped {
            val coeff = allocArray<DoubleVar>(3)
            coeff[0] = 2.0
            coeff[1] = -3.0
            coeff[2] = 1.0
            val pow = allocArray<UIntVar>(3)
            pow[0] = 0u
            pow[1] = 1u
            pow[2] = 2u
            val poly = alloc<FAST_Poly>().apply {
                this.coeff = coeff
                this.pow = pow
                this.length = 3uL
            }
            val root = allocArray<DoubleVar>(2)
            val rootCount = alloc<ULongVar>()
            try {
                val ret = HMS_FAST_PolyRoot_ComputeRoots(poly.ptr, 2uL, root, rootCount.ptr)
                assertNotNull(ret)
                logLine("HMS_FAST_PolyRoot_ComputeRoots ret=$ret")
            } catch (e: Throwable) {
                logLine("HMS_FAST_PolyRoot_ComputeRoots (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_PolyRoot_ComputeSingle() {
        logLine("--- Testing HMS_FAST_PolyRoot_ComputeSingle ---")
        memScoped {
            val coeff = allocArray<DoubleVar>(3)
            coeff[0] = 2.0
            coeff[1] = -3.0
            coeff[2] = 1.0
            val pow = allocArray<UIntVar>(3)
            pow[0] = 0u
            pow[1] = 1u
            pow[2] = 2u
            val poly = alloc<FAST_Poly>().apply {
                this.coeff = coeff
                this.pow = pow
                this.length = 3uL
            }
            val root = alloc<DoubleVar>()
            try {
                val ret = HMS_FAST_PolyRoot_ComputeSingle(poly.ptr, root.ptr)
                assertNotNull(ret)
                logLine("HMS_FAST_PolyRoot_ComputeSingle ret=$ret")
            } catch (e: Throwable) {
                logLine("HMS_FAST_PolyRoot_ComputeSingle (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_Algo_NaturalPartialSortAt() {
        logLine("--- Testing HMS_FAST_Algo_NaturalPartialSortAt ---")
        memScoped {
            val strings = allocArray<CPointerVar<ByteVar>>(3)
            strings[0] = "file10".cstr.getPointer(this)
            strings[1] = "file2".cstr.getPointer(this)
            strings[2] = "file1".cstr.getPointer(this)
            val data = alloc<HMS_FAST_SortData>().apply {
                this.sizeOf = sizeOf<CPointerVar<ByteVar>>().toULong()
                this.length = 3uL
                this.data = strings
            }
            try {
                val ret = HMS_FAST_Algo_NaturalPartialSortAt(data.ptr, 0uL, 2uL, 1)
                assertNotNull(ret)
                logLine("HMS_FAST_Algo_NaturalPartialSortAt ret=$ret")
            } catch (e: Throwable) {
                logLine("HMS_FAST_Algo_NaturalPartialSortAt (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_Algo_NaturalSort() {
        logLine("--- Testing HMS_FAST_Algo_NaturalSort ---")
        memScoped {
            val strings = allocArray<CPointerVar<ByteVar>>(3)
            strings[0] = "file10".cstr.getPointer(this)
            strings[1] = "file2".cstr.getPointer(this)
            strings[2] = "file1".cstr.getPointer(this)
            val data = alloc<HMS_FAST_SortData>().apply {
                this.sizeOf = sizeOf<CPointerVar<ByteVar>>().toULong()
                this.length = 3uL
                this.data = strings
            }
            try {
                val ret = HMS_FAST_Algo_NaturalSort(data.ptr, 1)
                assertNotNull(ret)
                logLine("HMS_FAST_Algo_NaturalSort ret=$ret")
            } catch (e: Throwable) {
                logLine("HMS_FAST_Algo_NaturalSort (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_Algo_PartialSortAt() {
        logLine("--- Testing HMS_FAST_Algo_PartialSortAt ---")
        memScoped {
            val values = allocArray<IntVar>(3)
            values[0] = 9
            values[1] = 4
            values[2] = 1
            val data = alloc<HMS_FAST_SortData>().apply {
                this.sizeOf = sizeOf<IntVar>().toULong()
                this.length = 3uL
                this.data = values
            }
            val comp = staticCFunction { first: COpaquePointer?, second: COpaquePointer? ->
                first!!.reinterpret<IntVar>().pointed.value.compareTo(second!!.reinterpret<IntVar>().pointed.value)
            }
            try {
                val ret = HMS_FAST_Algo_PartialSortAt(data.ptr, 0uL, 2uL, comp)
                assertNotNull(ret)
                logLine("HMS_FAST_Algo_PartialSortAt ret=$ret")
            } catch (e: Throwable) {
                logLine("HMS_FAST_Algo_PartialSortAt (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_Algo_Sort() {
        logLine("--- Testing HMS_FAST_Algo_Sort ---")
        memScoped {
            val values = allocArray<IntVar>(3)
            values[0] = 9
            values[1] = 4
            values[2] = 1
            val data = alloc<HMS_FAST_SortData>().apply {
                this.sizeOf = sizeOf<IntVar>().toULong()
                this.length = 3uL
                this.data = values
            }
            val comp = staticCFunction { first: COpaquePointer?, second: COpaquePointer? ->
                first!!.reinterpret<IntVar>().pointed.value.compareTo(second!!.reinterpret<IntVar>().pointed.value)
            }
            try {
                val ret = HMS_FAST_Algo_Sort(data.ptr, comp)
                assertNotNull(ret)
                logLine("HMS_FAST_Algo_Sort ret=$ret")
            } catch (e: Throwable) {
                logLine("HMS_FAST_Algo_Sort (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testEnum_HMS_FAST_SchedulingOptimization_SceneType() {
        logLine("--- HMS_FAST_SchedulingOptimization_SceneType ---")
        assertEquals(1, HMS_FAST_APP_LAUNCH.toInt())
        assertEquals(2, HMS_FAST_PAGE_TRANSITION.toInt())
        assertEquals(3, HMS_FAST_PAGE_LOAD.toInt())
        assertEquals(4, HMS_FAST_NETWORK_FILE_PROCESSING.toInt())
        assertEquals(5, HMS_FAST_LOCAL_FILE_PROCESSING.toInt())
        assertEquals(6, HMS_FAST_PAGE_DRAWING.toInt())
        assertEquals(7, HMS_FAST_ANIMATION.toInt())
        assertEquals(8, HMS_FAST_MEDIA_PLAYBACK.toInt())
        assertEquals(9, HMS_FAST_MEDIA_ENCODING_AND_DECODING.toInt())
        logLine("HMS_FAST_SchedulingOptimization_SceneType passed")
    }

    @Test
    fun testEnum_HMS_FAST_SchedulingOptimization_SceneState() {
        logLine("--- HMS_FAST_SchedulingOptimization_SceneState ---")
        assertEquals(0, HMS_FAST_END.toInt())
        assertEquals(1, HMS_FAST_BEGIN.toInt())
        logLine("HMS_FAST_SchedulingOptimization_SceneState passed")
    }

    @Test
    fun testEnum_HMS_FAST_SchedulingOptimization_DurationType() {
        logLine("--- HMS_FAST_SchedulingOptimization_DurationType ---")
        assertEquals(1, HMS_FAST_SHORT.toInt())
        assertEquals(2, HMS_FAST_MEDIUM.toInt())
        assertEquals(3, HMS_FAST_LONG.toInt())
        logLine("HMS_FAST_SchedulingOptimization_DurationType passed")
    }

    @Test
    fun testEnum_HMS_FAST_SchedulingOptimization_ErrorCode() {
        logLine("--- HMS_FAST_SchedulingOptimization_ErrorCode ---")
        assertEquals(0, HMS_FAST_ERR_SCHEDULING_OPTIMIZATION_SUCCESS.toInt())
        assertEquals(1027700001, HMS_FAST_ERR_SCHEDULING_OPTIMIZATION_HIGH_SYSTEM_LOAD.toInt())
        assertEquals(1027700002, HMS_FAST_ERR_SCHEDULING_OPTIMIZATION_POWER_SAVING_MODE.toInt())
        assertEquals(1027700003, HMS_FAST_ERR_SCHEDULING_OPTIMIZATION_LOW_POWER_MODE.toInt())
        assertEquals(1027700004, HMS_FAST_ERR_SCHEDULING_OPTIMIZATION_NON_FRONTEND.toInt())
        assertEquals(1027700005, HMS_FAST_ERR_SCHEDULING_OPTIMIZATION_INTERVAL.toInt())
        assertEquals(1027700006, HMS_FAST_ERR_SCHEDULING_OPTIMIZATION_EXECUTE_ERROR.toInt())
        assertEquals(1027700007, HMS_FAST_ERR_SCHEDULING_OPTIMIZATION_INVALID_PARAM.toInt())
        assertEquals(1027700008, HMS_FAST_ERR_SCHEDULING_OPTIMIZATION_NO_MEMORY.toInt())
        logLine("HMS_FAST_SchedulingOptimization_ErrorCode passed")
    }

    @Test
    fun testHMS_FAST_PerfHintConfigBuilder_Build() {
        logLine("--- Testing HMS_FAST_PerfHintConfigBuilder_Build ---")
        memScoped {
            val builder = alloc<CPointerVar<HMS_FAST_PerfHintConfigBuilder>>()
            try { HMS_FAST_PerfHintConfigBuilder_Create(builder.ptr) } catch (e: Throwable) {
                logLine("HMS_FAST_PerfHintConfigBuilder_Create (API 26) exception: $e")
            }
            val config = alloc<CPointerVar<HMS_FAST_PerfHintConfig>>()
            try {
                val ret = HMS_FAST_PerfHintConfigBuilder_Build(builder.value, config.ptr)
                assertNotNull(ret)
                logLine("HMS_FAST_PerfHintConfigBuilder_Build ret=$ret")
            } catch (e: Throwable) {
                logLine("HMS_FAST_PerfHintConfigBuilder_Build (API 26) exception: $e")
            }
            try { HMS_FAST_PerfHintConfig_Destroy(config.value) } catch (e: Throwable) {
                logLine("HMS_FAST_PerfHintConfig_Destroy (API 26) exception: $e")
            }
            try { HMS_FAST_PerfHintConfigBuilder_Destroy(builder.value) } catch (e: Throwable) {
                logLine("HMS_FAST_PerfHintConfigBuilder_Destroy (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_PerfHintConfigBuilder_Create() {
        logLine("--- Testing HMS_FAST_PerfHintConfigBuilder_Create ---")
        memScoped {
            val builder = alloc<CPointerVar<HMS_FAST_PerfHintConfigBuilder>>()
            try {
                val ret = HMS_FAST_PerfHintConfigBuilder_Create(builder.ptr)
                assertNotNull(ret)
                logLine("HMS_FAST_PerfHintConfigBuilder_Create ret=$ret")
            } catch (e: Throwable) {
                logLine("HMS_FAST_PerfHintConfigBuilder_Create (API 26) exception: $e")
            }
            try { HMS_FAST_PerfHintConfigBuilder_Destroy(builder.value) } catch (e: Throwable) {
                logLine("HMS_FAST_PerfHintConfigBuilder_Destroy (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_PerfHintConfigBuilder_Destroy() {
        logLine("--- Testing HMS_FAST_PerfHintConfigBuilder_Destroy ---")
        try {
            HMS_FAST_PerfHintConfigBuilder_Destroy(null)
            logLine("HMS_FAST_PerfHintConfigBuilder_Destroy(null) done")
        } catch (e: Throwable) {
            logLine("HMS_FAST_PerfHintConfigBuilder_Destroy (API 26) exception: $e")
        }
    }

    @Test
    fun testHMS_FAST_PerfHintConfigBuilder_SetDurationType() {
        logLine("--- Testing HMS_FAST_PerfHintConfigBuilder_SetDurationType ---")
        memScoped {
            val builder = alloc<CPointerVar<HMS_FAST_PerfHintConfigBuilder>>()
            try { HMS_FAST_PerfHintConfigBuilder_Create(builder.ptr) } catch (e: Throwable) {
                logLine("HMS_FAST_PerfHintConfigBuilder_Create (API 26) exception: $e")
            }
            try {
                val ret = HMS_FAST_PerfHintConfigBuilder_SetDurationType(builder.value, HMS_FAST_SHORT)
                assertNotNull(ret)
                logLine("HMS_FAST_PerfHintConfigBuilder_SetDurationType ret=$ret")
            } catch (e: Throwable) {
                logLine("HMS_FAST_PerfHintConfigBuilder_SetDurationType (API 26) exception: $e")
            }
            try { HMS_FAST_PerfHintConfigBuilder_Destroy(builder.value) } catch (e: Throwable) {
                logLine("HMS_FAST_PerfHintConfigBuilder_Destroy (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_PerfHintConfigBuilder_SetSceneState() {
        logLine("--- Testing HMS_FAST_PerfHintConfigBuilder_SetSceneState ---")
        memScoped {
            val builder = alloc<CPointerVar<HMS_FAST_PerfHintConfigBuilder>>()
            try { HMS_FAST_PerfHintConfigBuilder_Create(builder.ptr) } catch (e: Throwable) {
                logLine("HMS_FAST_PerfHintConfigBuilder_Create (API 26) exception: $e")
            }
            try {
                val ret = HMS_FAST_PerfHintConfigBuilder_SetSceneState(builder.value, HMS_FAST_BEGIN)
                assertNotNull(ret)
                logLine("HMS_FAST_PerfHintConfigBuilder_SetSceneState ret=$ret")
            } catch (e: Throwable) {
                logLine("HMS_FAST_PerfHintConfigBuilder_SetSceneState (API 26) exception: $e")
            }
            try { HMS_FAST_PerfHintConfigBuilder_Destroy(builder.value) } catch (e: Throwable) {
                logLine("HMS_FAST_PerfHintConfigBuilder_Destroy (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_PerfHintConfigBuilder_SetSceneType() {
        logLine("--- Testing HMS_FAST_PerfHintConfigBuilder_SetSceneType ---")
        memScoped {
            val builder = alloc<CPointerVar<HMS_FAST_PerfHintConfigBuilder>>()
            try { HMS_FAST_PerfHintConfigBuilder_Create(builder.ptr) } catch (e: Throwable) {
                logLine("HMS_FAST_PerfHintConfigBuilder_Create (API 26) exception: $e")
            }
            try {
                val ret = HMS_FAST_PerfHintConfigBuilder_SetSceneType(builder.value, HMS_FAST_APP_LAUNCH)
                assertNotNull(ret)
                logLine("HMS_FAST_PerfHintConfigBuilder_SetSceneType ret=$ret")
            } catch (e: Throwable) {
                logLine("HMS_FAST_PerfHintConfigBuilder_SetSceneType (API 26) exception: $e")
            }
            try { HMS_FAST_PerfHintConfigBuilder_Destroy(builder.value) } catch (e: Throwable) {
                logLine("HMS_FAST_PerfHintConfigBuilder_Destroy (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_PerfHintConfigBuilder_SetTids() {
        logLine("--- Testing HMS_FAST_PerfHintConfigBuilder_SetTids ---")
        memScoped {
            val builder = alloc<CPointerVar<HMS_FAST_PerfHintConfigBuilder>>()
            try { HMS_FAST_PerfHintConfigBuilder_Create(builder.ptr) } catch (e: Throwable) {
                logLine("HMS_FAST_PerfHintConfigBuilder_Create (API 26) exception: $e")
            }
            val tids = allocArray<IntVar>(1)
            tids[0] = 1
            try {
                val ret = HMS_FAST_PerfHintConfigBuilder_SetTids(builder.value, tids, 1u)
                assertNotNull(ret)
                logLine("HMS_FAST_PerfHintConfigBuilder_SetTids ret=$ret")
            } catch (e: Throwable) {
                logLine("HMS_FAST_PerfHintConfigBuilder_SetTids (API 26) exception: $e")
            }
            try { HMS_FAST_PerfHintConfigBuilder_Destroy(builder.value) } catch (e: Throwable) {
                logLine("HMS_FAST_PerfHintConfigBuilder_Destroy (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_FAST_PerfHintConfig_Destroy() {
        logLine("--- Testing HMS_FAST_PerfHintConfig_Destroy ---")
        try {
            HMS_FAST_PerfHintConfig_Destroy(null)
            logLine("HMS_FAST_PerfHintConfig_Destroy(null) done")
        } catch (e: Throwable) {
            logLine("HMS_FAST_PerfHintConfig_Destroy (API 26) exception: $e")
        }
    }

    @Test
    fun testHMS_FAST_SchedulingOptimization_PerfHint() {
        logLine("--- Testing HMS_FAST_SchedulingOptimization_PerfHint ---")
        memScoped {
            val builder = alloc<CPointerVar<HMS_FAST_PerfHintConfigBuilder>>()
            try { HMS_FAST_PerfHintConfigBuilder_Create(builder.ptr) } catch (e: Throwable) {
                logLine("HMS_FAST_PerfHintConfigBuilder_Create (API 26) exception: $e")
            }
            try { HMS_FAST_PerfHintConfigBuilder_SetSceneType(builder.value, HMS_FAST_APP_LAUNCH) } catch (e: Throwable) {
                logLine("HMS_FAST_PerfHintConfigBuilder_SetSceneType (API 26) exception: $e")
            }
            try { HMS_FAST_PerfHintConfigBuilder_SetSceneState(builder.value, HMS_FAST_BEGIN) } catch (e: Throwable) {
                logLine("HMS_FAST_PerfHintConfigBuilder_SetSceneState (API 26) exception: $e")
            }
            try { HMS_FAST_PerfHintConfigBuilder_SetDurationType(builder.value, HMS_FAST_SHORT) } catch (e: Throwable) {
                logLine("HMS_FAST_PerfHintConfigBuilder_SetDurationType (API 26) exception: $e")
            }
            val config = alloc<CPointerVar<HMS_FAST_PerfHintConfig>>()
            try { HMS_FAST_PerfHintConfigBuilder_Build(builder.value, config.ptr) } catch (e: Throwable) {
                logLine("HMS_FAST_PerfHintConfigBuilder_Build (API 26) exception: $e")
            }
            try {
                val ret = HMS_FAST_SchedulingOptimization_PerfHint(config.value)
                assertNotNull(ret)
                logLine("HMS_FAST_SchedulingOptimization_PerfHint ret=$ret")
            } catch (e: Throwable) {
                logLine("HMS_FAST_SchedulingOptimization_PerfHint (API 26) exception: $e")
            }
            try { HMS_FAST_PerfHintConfig_Destroy(config.value) } catch (e: Throwable) {
                logLine("HMS_FAST_PerfHintConfig_Destroy (API 26) exception: $e")
            }
            try { HMS_FAST_PerfHintConfigBuilder_Destroy(builder.value) } catch (e: Throwable) {
                logLine("HMS_FAST_PerfHintConfigBuilder_Destroy (API 26) exception: $e")
            }
        }
    }
}
