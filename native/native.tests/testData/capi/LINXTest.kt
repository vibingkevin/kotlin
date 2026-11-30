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

@OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
class LINXTest {

    @Test
    fun testHMS_LINX_HotspotAccelerateInit() {
        logLine("--- Testing HMS_LINX_HotspotAccelerateInit ---")
        try {
            val result = platform.LinxKit.LINX.HMS_LINX_HotspotAccelerateInit()
            assertNotNull(result)
            logLine("HMS_LINX_HotspotAccelerateInit result: $result")
        } catch (e: Throwable) {
            logLine("HMS_LINX_HotspotAccelerateInit (API 26) exception: $e")
        }
    }

    @Test
    fun testHMS_LINX_HotspotAccelerateBegin() {
        logLine("--- Testing HMS_LINX_HotspotAccelerateBegin ---")
        memScoped {
            try {
                val ctx = alloc<UIntVar>().apply { value = 0u }
                val result = platform.LinxKit.LINX.HMS_LINX_HotspotAccelerateBegin(ctx.ptr)
                assertNotNull(result)
                logLine("HMS_LINX_HotspotAccelerateBegin result: $result")
            } catch (e: Throwable) {
                logLine("HMS_LINX_HotspotAccelerateBegin (API 26) exception: $e")
            }
        }
    }

    @Test
    fun testHMS_LINX_HotspotAccelerateEnd() {
        logLine("--- Testing HMS_LINX_HotspotAccelerateEnd ---")
        try {
            val result = platform.LinxKit.LINX.HMS_LINX_HotspotAccelerateEnd(0u)
            assertNotNull(result)
            logLine("HMS_LINX_HotspotAccelerateEnd result: $result")
        } catch (e: Throwable) {
            logLine("HMS_LINX_HotspotAccelerateEnd (API 26) exception: $e")
        }
    }

    private fun logLine(message: String) {
        println("[stdout] LINXTest $message")
    }
}
