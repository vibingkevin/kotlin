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

package org.jetbrains.kotlin.native.executors

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.time.Duration.Companion.ZERO

class OhosDeviceApiLevelTest {
    companion object {
        private const val FAKE_HDC = "/tmp/fake-hdc-api-level"
    }

    @BeforeEach
    fun clearCache() {
        OhosDeviceApiLevel.clearCache()
    }

    @Test
    fun `query parses api level and uses -t when deviceId is set`() {
        val recording = RecordingExecutor(outputs = listOf("26 \n"), exitCodes = listOf(0))
        val api = OhosDeviceApiLevel(
            hostExecutor = recording,
            hdcAbsolutePath = FAKE_HDC,
            deviceId = "23E0123523000348",
        ).query()

        assertEquals(26, api)
        assertEquals(1, recording.requests.size)
        val req = recording.requests.single()
        assertEquals(FAKE_HDC, req.executableAbsolutePath)
        assertEquals(
            listOf("-t", "23E0123523000348", "shell", "param", "get", "const.ohos.apiversion"),
            req.args.toList(),
        )
    }

    @Test
    fun `query without deviceId omits -t`() {
        val recording = RecordingExecutor(outputs = listOf("22"), exitCodes = listOf(0))
        val api = OhosDeviceApiLevel(
            hostExecutor = recording,
            hdcAbsolutePath = FAKE_HDC,
            deviceId = null,
        ).query()

        assertEquals(22, api)
        assertEquals(
            listOf("shell", "param", "get", "const.ohos.apiversion"),
            recording.requests.single().args.toList(),
        )
    }

    @Test
    fun `query fails hard on non-zero hdc exit`() {
        val recording = RecordingExecutor(outputs = listOf("fail"), exitCodes = listOf(1))
        val error = assertThrows<IllegalStateException> {
            OhosDeviceApiLevel(
                hostExecutor = recording,
                hdcAbsolutePath = FAKE_HDC,
                deviceId = "deadbeef",
            ).query()
        }
        assertTrue(error.message!!.contains("Failed to read OHOS API level"))
        assertTrue(error.message!!.contains("exit=1"))
    }

    @Test
    fun `query fails hard on unparseable output`() {
        val recording = RecordingExecutor(outputs = listOf("not-a-number"), exitCodes = listOf(0))
        val error = assertThrows<IllegalStateException> {
            OhosDeviceApiLevel(
                hostExecutor = recording,
                hdcAbsolutePath = FAKE_HDC,
            ).query()
        }
        assertTrue(error.message!!.contains("Unparseable OHOS API level"))
    }

    private class RecordingExecutor(
        private val outputs: List<String>,
        private val exitCodes: List<Int>,
    ) : Executor {
        val requests = mutableListOf<ExecuteRequest>()
        private var callIndex = 0

        override fun execute(request: ExecuteRequest): ExecuteResponse {
            requests.add(request)
            val output = outputs.getOrElse(callIndex) { "" }
            val exitCode = exitCodes.getOrElse(callIndex) { 0 }
            callIndex++
            request.stdout.write(output.toByteArray())
            return ExecuteResponse(exitCode = exitCode, executionTime = ZERO)
        }
    }
}
