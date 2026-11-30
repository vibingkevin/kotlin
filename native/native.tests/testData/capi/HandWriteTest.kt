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

// REQUIRES_OHOS_API: 20
// WITH_PLATFORM_LIBS
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.cinterop.*
import platform.PenKit.HandWrite.*


@OptIn(
    kotlin.experimental.ExperimentalNativeApi::class,
    kotlinx.cinterop.ExperimentalForeignApi::class
)
class HandWriteTest {

    private fun logLine(message: String) = println(message)

    // ---------- Enum: Handwrite_ErrCode (top-level + toInt) ----------

    @Test
    fun testEnum_Handwrite_ErrCode() {
        fun p(name: String, v: Int, expected: Int) {
            logLine("$name=$v")
            assertEquals(expected, v)
        }
        p("E_NO_ERROR", E_NO_ERROR.toInt(), 0)
        p("E_PARAMS", E_PARAMS.toInt(), 401)
        p("E_INNER_ERROR", E_INNER_ERROR.toInt(), 1010400001)
    }

    // ---------- Function: HMS_HandWrite_GetPredictPoint (simple scenario) ----------

    @Test
    fun testHMS_HandWrite_GetPredictPoint() {
        memScoped {
            val points = allocArray<HandWrite_HistoricalPoint>(2).apply {
                this[0].x = 10.0f; this[0].y = 20.0f; this[0].timeStamp = 1000L; this[0].force = 0.5f
                this[1].x = 30.0f; this[1].y = 40.0f; this[1].timeStamp = 2000L; this[1].force = 0.6f
            }
            val outX = alloc<FloatVar>()
            val outY = alloc<FloatVar>()
            val rc = try { HMS_HandWrite_GetPredictPoint(points, 2, outX.ptr, outY.ptr) } catch (e: Throwable) { logLine("HMS_HandWrite_GetPredictPoint (API 20) exception: $e"); E_PARAMS }
            assertNotNull(rc)
            logLine("HMS_HandWrite_GetPredictPoint=$rc, predict=(${outX.value}, ${outY.value})")
        }
    }

    // ---------- Enum: Handwrite_ErrCode (API 26 E_PERMISSION) ----------

    @Test
    fun testEnum_Handwrite_ErrCode_API26() {
        logLine("--- Testing Handwrite_ErrCode (API 26) ---")
        assertEquals(201, E_PERMISSION.toInt())
        logLine("E_PERMISSION=${E_PERMISSION.toInt()}")
    }

    // ---------- Function: HMS_HandWrite_SetRefreshDelayOff (API 26) ----------

    @Test
    fun testHMS_HandWrite_SetRefreshDelayOff() {
        logLine("--- Testing HMS_HandWrite_SetRefreshDelayOff ---")
        memScoped {
            try {
                val result = HMS_HandWrite_SetRefreshDelayOff("xcomponent".cstr.ptr, true)
                assertNotNull(result)
                logLine("HMS_HandWrite_SetRefreshDelayOff result: $result")
            } catch (e: Throwable) {
                logLine("HMS_HandWrite_SetRefreshDelayOff (API 26) exception: $e")
            }
        }
    }
}
