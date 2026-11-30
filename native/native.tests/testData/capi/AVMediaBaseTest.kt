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

// REQUIRES_OHOS_API: 23
// WITH_PLATFORM_LIBS
import kotlin.test.*
import kotlinx.cinterop.*
import platform.MediaKit.AVMediaBase.*

@OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
class AVMediaBaseTest {

    private fun logLine(message: String) {
        println("[stdout] AVMediaBaseTest $message")
    }

    @Test
    fun testSeekModeEnumValues() {
        logLine("--- OH_AVMedia_SeekMode ---")
        logLine(
            "NEXT_SYNC=$OH_AVMEDIA_SEEK_NEXT_SYNC " +
                "PREVIOUS_SYNC=$OH_AVMEDIA_SEEK_PREVIOUS_SYNC " +
                "CLOSEST_SYNC=$OH_AVMEDIA_SEEK_CLOSEST_SYNC " +
                "CLOSEST=$OH_AVMEDIA_SEEK_CLOSEST"
        )
        assertEquals(0, OH_AVMEDIA_SEEK_NEXT_SYNC.toInt())
        assertEquals(1, OH_AVMEDIA_SEEK_PREVIOUS_SYNC.toInt())
        assertEquals(2, OH_AVMEDIA_SEEK_CLOSEST_SYNC.toInt())
        assertEquals(3, OH_AVMEDIA_SEEK_CLOSEST.toInt())
    }
}
