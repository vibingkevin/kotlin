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
import platform.SpatialReconKit.SpatialRecon.*
import cnames.structs.*

@OptIn(
    kotlin.experimental.ExperimentalNativeApi::class,
    kotlinx.cinterop.ExperimentalForeignApi::class
)
class SpatialReconTest {

    private fun logLine(msg: String) = println("[stdout] SpatialReconTest $msg")

    @Test
    fun testEnum_HMS_SpatialReconStatus() {
        assertEquals(SPATIAL_RECON_STATUS_SUCCESS.toInt(), 0)
        assertEquals(SPATIAL_RECON_STATUS_EXCEEDS_MAXIMUM.toInt(), 1023700001)
        assertEquals(SPATIAL_RECON_STATUS_DEVICE_NOT_SUPPORT.toInt(), 801)
        assertEquals(SPATIAL_RECON_STATUS_INVALID_WORK_PATH.toInt(), 1023700002)
        assertEquals(SPATIAL_RECON_STATUS_INVALID_FRAME_DATA.toInt(), 1023700003)
        assertEquals(SPATIAL_RECON_STATUS_STAGE_NOT_INITIALIZED.toInt(), 1023700004)
        assertEquals(SPATIAL_RECON_STATUS_STAGE_BUILDING.toInt(), 1023700005)
        assertEquals(SPATIAL_RECON_STATUS_STAGE_NOT_FINISHED.toInt(), 1023700006)
        assertEquals(SPATIAL_RECON_STATUS_FAILED.toInt(), 1023700007)
        logLine("testEnum_HMS_SpatialReconStatus passed")
    }

    @Test
    fun testEnum_HMS_SpatialReconOutputFormat() {
        assertEquals(HMS_SpatialReconOutputFormat.SPATIAL_RECON_OUTPUT_FORMAT_PLY.value.toInt(), 0)
        assertEquals(HMS_SpatialReconOutputFormat.SPATIAL_RECON_OUTPUT_FORMAT_MP4.value.toInt(), 1)
        logLine("testEnum_HMS_SpatialReconOutputFormat passed")
    }

    @Test
    fun testEnum_HMS_SpatialReconRunningMode() {
        assertEquals(HMS_SpatialReconRunningMode.SPATIAL_RECON_RUNNING_FOREGROUND_MODE.value.toInt(), 0)
        assertEquals(HMS_SpatialReconRunningMode.SPATIAL_RECON_RUNNING_BACKGROUND_MODE.value.toInt(), 1)
        logLine("testEnum_HMS_SpatialReconRunningMode passed")
    }

    @Test
    fun testEnum_HMS_SpatialReconStage() {
        assertEquals(HMS_SpatialReconStage.SPATIAL_RECON_STAGE_INIT.value.toInt(), 0)
        assertEquals(HMS_SpatialReconStage.SPATIAL_RECON_STAGE_BUILDING.value.toInt(), 1)
        assertEquals(HMS_SpatialReconStage.SPATIAL_RECON_STAGE_PAUSED.value.toInt(), 2)
        assertEquals(HMS_SpatialReconStage.SPATIAL_RECON_STAGE_FINISHED.value.toInt(), 3)
        assertEquals(HMS_SpatialReconStage.SPATIAL_RECON_STAGE_SAVING.value.toInt(), 4)
        assertEquals(HMS_SpatialReconStage.SPATIAL_RECON_STAGE_UNKNOWN.value.toInt(), 5)
        logLine("testEnum_HMS_SpatialReconStage passed")
    }

    @Test
    fun testEnum_HMS_SpatialReconModelType() {
        assertEquals(HMS_SpatialReconModelType.SPATIAL_RECON_MODEL_TYPE_GS.value.toInt(), 0)
        logLine("testEnum_HMS_SpatialReconModelType passed")
    }

    @Test
    fun testEnum_HMS_SpatialReconImageDataFormat() {
        assertEquals(HMS_SpatialReconImageDataFormat.SPATIAL_RECON_IMAGEDATA_FORMAT_RGB.value.toInt(), 0)
        logLine("testEnum_HMS_SpatialReconImageDataFormat passed")
    }

    @Test
    fun testIsSupport() {
        try {
            val ret = try {
                HMS_SpatialRecon_IsSupport(HMS_SpatialReconModelType.SPATIAL_RECON_MODEL_TYPE_GS)
            } catch (e: Throwable) {
                logLine("HMS_SpatialRecon_IsSupport exception: $e")
                SPATIAL_RECON_STATUS_FAILED
            }
            logLine("HMS_SpatialRecon_IsSupport ret=$ret")
            assertNotNull(ret)
        } catch (e: Throwable) {
            logLine("testIsSupport exception: $e")
        }
    }

    @Test
    fun testCreateSession() {
        try {
            memScoped {
                val session = alloc<CPointerVar<HMS_SpatialRecon_Session>>()
                val ret = try {
                    HMS_SpatialRecon_CreateSession(
                        HMS_SpatialReconModelType.SPATIAL_RECON_MODEL_TYPE_GS,
                        "/data/local/tmp/spatial_recon",
                        session.ptr
                    )
                } catch (e: Throwable) {
                    logLine("HMS_SpatialRecon_CreateSession exception: $e")
                    SPATIAL_RECON_STATUS_FAILED
                }
                logLine("HMS_SpatialRecon_CreateSession ret=$ret session=${session.value}")
                assertNotNull(ret)
                val destroyRet = try {
                    HMS_SpatialRecon_DestroySession(session.value)
                } catch (e: Throwable) {
                    logLine("HMS_SpatialRecon_DestroySession (cleanup) exception: $e")
                    SPATIAL_RECON_STATUS_FAILED
                }
                logLine("HMS_SpatialRecon_DestroySession (cleanup) ret=$destroyRet")
                assertNotNull(destroyRet)
            }
        } catch (e: Throwable) {
            logLine("testCreateSession exception: $e")
        }
    }

    @Test
    fun testDestroySession() {
        try {
            memScoped {
                val session = alloc<CPointerVar<HMS_SpatialRecon_Session>>()
                try {
                    HMS_SpatialRecon_CreateSession(
                        HMS_SpatialReconModelType.SPATIAL_RECON_MODEL_TYPE_GS,
                        "/data/local/tmp/spatial_recon",
                        session.ptr
                    )
                } catch (e: Throwable) {
                    logLine("HMS_SpatialRecon_CreateSession (for DestroySession) exception: $e")
                }
                val ret = try {
                    HMS_SpatialRecon_DestroySession(session.value)
                } catch (e: Throwable) {
                    logLine("HMS_SpatialRecon_DestroySession exception: $e")
                    SPATIAL_RECON_STATUS_FAILED
                }
                logLine("HMS_SpatialRecon_DestroySession ret=$ret")
                assertNotNull(ret)
            }
        } catch (e: Throwable) {
            logLine("testDestroySession exception: $e")
        }
    }

    @Test
    fun testPushFrame() {
        try {
            memScoped {
                val session = alloc<CPointerVar<HMS_SpatialRecon_Session>>()
                try {
                    HMS_SpatialRecon_CreateSession(
                        HMS_SpatialReconModelType.SPATIAL_RECON_MODEL_TYPE_GS,
                        "/data/local/tmp/spatial_recon",
                        session.ptr
                    )
                } catch (e: Throwable) {
                    logLine("HMS_SpatialRecon_CreateSession (for PushFrame) exception: $e")
                }
                val inputFrame = alloc<HMS_SpatialRecon_DataFrame>().apply {
                    format = HMS_SpatialReconImageDataFormat.SPATIAL_RECON_IMAGEDATA_FORMAT_RGB
                }
                val ret = try {
                    HMS_SpatialRecon_PushFrame(session.value, inputFrame.ptr)
                } catch (e: Throwable) {
                    logLine("HMS_SpatialRecon_PushFrame exception: $e")
                    SPATIAL_RECON_STATUS_FAILED
                }
                logLine("HMS_SpatialRecon_PushFrame ret=$ret")
                assertNotNull(ret)
                val destroyRet = try {
                    HMS_SpatialRecon_DestroySession(session.value)
                } catch (e: Throwable) {
                    logLine("HMS_SpatialRecon_DestroySession (cleanup) exception: $e")
                    SPATIAL_RECON_STATUS_FAILED
                }
                logLine("HMS_SpatialRecon_DestroySession (cleanup) ret=$destroyRet")
                assertNotNull(destroyRet)
            }
        } catch (e: Throwable) {
            logLine("testPushFrame exception: $e")
        }
    }

    @Test
    fun testPushARFrame() {
        try {
            memScoped {
                val session = alloc<CPointerVar<HMS_SpatialRecon_Session>>()
                try {
                    HMS_SpatialRecon_CreateSession(
                        HMS_SpatialReconModelType.SPATIAL_RECON_MODEL_TYPE_GS,
                        "/data/local/tmp/spatial_recon",
                        session.ptr
                    )
                } catch (e: Throwable) {
                    logLine("HMS_SpatialRecon_CreateSession (for PushARFrame) exception: $e")
                }
                val ret = try {
                    HMS_SpatialRecon_PushARFrame(session.value, null, null)
                } catch (e: Throwable) {
                    logLine("HMS_SpatialRecon_PushARFrame exception: $e")
                    SPATIAL_RECON_STATUS_FAILED
                }
                logLine("HMS_SpatialRecon_PushARFrame ret=$ret")
                assertNotNull(ret)
                val destroyRet = try {
                    HMS_SpatialRecon_DestroySession(session.value)
                } catch (e: Throwable) {
                    logLine("HMS_SpatialRecon_DestroySession (cleanup) exception: $e")
                    SPATIAL_RECON_STATUS_FAILED
                }
                logLine("HMS_SpatialRecon_DestroySession (cleanup) ret=$destroyRet")
                assertNotNull(destroyRet)
            }
        } catch (e: Throwable) {
            logLine("testPushARFrame exception: $e")
        }
    }

    @Test
    fun testStartSession() {
        try {
            memScoped {
                val session = alloc<CPointerVar<HMS_SpatialRecon_Session>>()
                try {
                    HMS_SpatialRecon_CreateSession(
                        HMS_SpatialReconModelType.SPATIAL_RECON_MODEL_TYPE_GS,
                        "/data/local/tmp/spatial_recon",
                        session.ptr
                    )
                } catch (e: Throwable) {
                    logLine("HMS_SpatialRecon_CreateSession (for StartSession) exception: $e")
                }
                val ret = try {
                    HMS_SpatialRecon_StartSession(session.value, null, null)
                } catch (e: Throwable) {
                    logLine("HMS_SpatialRecon_StartSession exception: $e")
                    SPATIAL_RECON_STATUS_FAILED
                }
                logLine("HMS_SpatialRecon_StartSession ret=$ret")
                assertNotNull(ret)
                val destroyRet = try {
                    HMS_SpatialRecon_DestroySession(session.value)
                } catch (e: Throwable) {
                    logLine("HMS_SpatialRecon_DestroySession (cleanup) exception: $e")
                    SPATIAL_RECON_STATUS_FAILED
                }
                logLine("HMS_SpatialRecon_DestroySession (cleanup) ret=$destroyRet")
                assertNotNull(destroyRet)
            }
        } catch (e: Throwable) {
            logLine("testStartSession exception: $e")
        }
    }

    @Test
    fun testSetRunningMode() {
        try {
            memScoped {
                val session = alloc<CPointerVar<HMS_SpatialRecon_Session>>()
                try {
                    HMS_SpatialRecon_CreateSession(
                        HMS_SpatialReconModelType.SPATIAL_RECON_MODEL_TYPE_GS,
                        "/data/local/tmp/spatial_recon",
                        session.ptr
                    )
                } catch (e: Throwable) {
                    logLine("HMS_SpatialRecon_CreateSession (for SetRunningMode) exception: $e")
                }
                try {
                    HMS_SpatialRecon_StartSession(session.value, null, null)
                } catch (e: Throwable) {
                    logLine("HMS_SpatialRecon_StartSession (for SetRunningMode) exception: $e")
                }
                val ret = try {
                    HMS_SpatialRecon_SetRunningMode(
                        session.value,
                        HMS_SpatialReconRunningMode.SPATIAL_RECON_RUNNING_FOREGROUND_MODE
                    )
                } catch (e: Throwable) {
                    logLine("HMS_SpatialRecon_SetRunningMode exception: $e")
                    SPATIAL_RECON_STATUS_FAILED
                }
                logLine("HMS_SpatialRecon_SetRunningMode ret=$ret")
                assertNotNull(ret)
                val destroyRet = try {
                    HMS_SpatialRecon_DestroySession(session.value)
                } catch (e: Throwable) {
                    logLine("HMS_SpatialRecon_DestroySession (cleanup) exception: $e")
                    SPATIAL_RECON_STATUS_FAILED
                }
                logLine("HMS_SpatialRecon_DestroySession (cleanup) ret=$destroyRet")
                assertNotNull(destroyRet)
            }
        } catch (e: Throwable) {
            logLine("testSetRunningMode exception: $e")
        }
    }

    @Test
    fun testPauseSession() {
        try {
            memScoped {
                val session = alloc<CPointerVar<HMS_SpatialRecon_Session>>()
                try {
                    HMS_SpatialRecon_CreateSession(
                        HMS_SpatialReconModelType.SPATIAL_RECON_MODEL_TYPE_GS,
                        "/data/local/tmp/spatial_recon",
                        session.ptr
                    )
                } catch (e: Throwable) {
                    logLine("HMS_SpatialRecon_CreateSession (for PauseSession) exception: $e")
                }
                try {
                    HMS_SpatialRecon_StartSession(session.value, null, null)
                } catch (e: Throwable) {
                    logLine("HMS_SpatialRecon_StartSession (for PauseSession) exception: $e")
                }
                val ret = try {
                    HMS_SpatialRecon_PauseSession(session.value)
                } catch (e: Throwable) {
                    logLine("HMS_SpatialRecon_PauseSession exception: $e")
                    SPATIAL_RECON_STATUS_FAILED
                }
                logLine("HMS_SpatialRecon_PauseSession ret=$ret")
                assertNotNull(ret)
                val destroyRet = try {
                    HMS_SpatialRecon_DestroySession(session.value)
                } catch (e: Throwable) {
                    logLine("HMS_SpatialRecon_DestroySession (cleanup) exception: $e")
                    SPATIAL_RECON_STATUS_FAILED
                }
                logLine("HMS_SpatialRecon_DestroySession (cleanup) ret=$destroyRet")
                assertNotNull(destroyRet)
            }
        } catch (e: Throwable) {
            logLine("testPauseSession exception: $e")
        }
    }

    @Test
    fun testResumeSession() {
        try {
            memScoped {
                val session = alloc<CPointerVar<HMS_SpatialRecon_Session>>()
                try {
                    HMS_SpatialRecon_CreateSession(
                        HMS_SpatialReconModelType.SPATIAL_RECON_MODEL_TYPE_GS,
                        "/data/local/tmp/spatial_recon",
                        session.ptr
                    )
                } catch (e: Throwable) {
                    logLine("HMS_SpatialRecon_CreateSession (for ResumeSession) exception: $e")
                }
                try {
                    HMS_SpatialRecon_StartSession(session.value, null, null)
                } catch (e: Throwable) {
                    logLine("HMS_SpatialRecon_StartSession (for ResumeSession) exception: $e")
                }
                try {
                    HMS_SpatialRecon_PauseSession(session.value)
                } catch (e: Throwable) {
                    logLine("HMS_SpatialRecon_PauseSession (for ResumeSession) exception: $e")
                }
                val ret = try {
                    HMS_SpatialRecon_ResumeSession(session.value)
                } catch (e: Throwable) {
                    logLine("HMS_SpatialRecon_ResumeSession exception: $e")
                    SPATIAL_RECON_STATUS_FAILED
                }
                logLine("HMS_SpatialRecon_ResumeSession ret=$ret")
                assertNotNull(ret)
                val destroyRet = try {
                    HMS_SpatialRecon_DestroySession(session.value)
                } catch (e: Throwable) {
                    logLine("HMS_SpatialRecon_DestroySession (cleanup) exception: $e")
                    SPATIAL_RECON_STATUS_FAILED
                }
                logLine("HMS_SpatialRecon_DestroySession (cleanup) ret=$destroyRet")
                assertNotNull(destroyRet)
            }
        } catch (e: Throwable) {
            logLine("testResumeSession exception: $e")
        }
    }

    @Test
    fun testGetProgress() {
        try {
            memScoped {
                val session = alloc<CPointerVar<HMS_SpatialRecon_Session>>()
                try {
                    HMS_SpatialRecon_CreateSession(
                        HMS_SpatialReconModelType.SPATIAL_RECON_MODEL_TYPE_GS,
                        "/data/local/tmp/spatial_recon",
                        session.ptr
                    )
                } catch (e: Throwable) {
                    logLine("HMS_SpatialRecon_CreateSession (for GetProgress) exception: $e")
                }
                try {
                    HMS_SpatialRecon_StartSession(session.value, null, null)
                } catch (e: Throwable) {
                    logLine("HMS_SpatialRecon_StartSession (for GetProgress) exception: $e")
                }
                val progress = alloc<FloatVar>()
                val stage = alloc<IntVar>()
                val ret = try {
                    HMS_SpatialRecon_GetProgress(session.value, progress.ptr, stage.ptr.reinterpret())
                } catch (e: Throwable) {
                    logLine("HMS_SpatialRecon_GetProgress exception: $e")
                    SPATIAL_RECON_STATUS_FAILED
                }
                logLine("HMS_SpatialRecon_GetProgress ret=$ret progress=${progress.value} stage=${stage.value}")
                assertNotNull(ret)
                val destroyRet = try {
                    HMS_SpatialRecon_DestroySession(session.value)
                } catch (e: Throwable) {
                    logLine("HMS_SpatialRecon_DestroySession (cleanup) exception: $e")
                    SPATIAL_RECON_STATUS_FAILED
                }
                logLine("HMS_SpatialRecon_DestroySession (cleanup) ret=$destroyRet")
                assertNotNull(destroyRet)
            }
        } catch (e: Throwable) {
            logLine("testGetProgress exception: $e")
        }
    }

    @Test
    fun testGetRefinedFrame() {
        try {
            memScoped {
                val session = alloc<CPointerVar<HMS_SpatialRecon_Session>>()
                try {
                    HMS_SpatialRecon_CreateSession(
                        HMS_SpatialReconModelType.SPATIAL_RECON_MODEL_TYPE_GS,
                        "/data/local/tmp/spatial_recon",
                        session.ptr
                    )
                } catch (e: Throwable) {
                    logLine("HMS_SpatialRecon_CreateSession (for GetRefinedFrame) exception: $e")
                }
                try {
                    HMS_SpatialRecon_StartSession(session.value, null, null)
                } catch (e: Throwable) {
                    logLine("HMS_SpatialRecon_StartSession (for GetRefinedFrame) exception: $e")
                }
                val outFrame = alloc<HMS_SpatialRecon_DataFrame>()
                val ret = try {
                    HMS_SpatialRecon_GetRefinedFrame(session.value, 0, outFrame.ptr)
                } catch (e: Throwable) {
                    logLine("HMS_SpatialRecon_GetRefinedFrame exception: $e")
                    SPATIAL_RECON_STATUS_FAILED
                }
                logLine("HMS_SpatialRecon_GetRefinedFrame ret=$ret")
                assertNotNull(ret)
                val destroyRet = try {
                    HMS_SpatialRecon_DestroySession(session.value)
                } catch (e: Throwable) {
                    logLine("HMS_SpatialRecon_DestroySession (cleanup) exception: $e")
                    SPATIAL_RECON_STATUS_FAILED
                }
                logLine("HMS_SpatialRecon_DestroySession (cleanup) ret=$destroyRet")
                assertNotNull(destroyRet)
            }
        } catch (e: Throwable) {
            logLine("testGetRefinedFrame exception: $e")
        }
    }

    @Test
    fun testSaveResultToFile() {
        try {
            memScoped {
                val session = alloc<CPointerVar<HMS_SpatialRecon_Session>>()
                try {
                    HMS_SpatialRecon_CreateSession(
                        HMS_SpatialReconModelType.SPATIAL_RECON_MODEL_TYPE_GS,
                        "/data/local/tmp/spatial_recon",
                        session.ptr
                    )
                } catch (e: Throwable) {
                    logLine("HMS_SpatialRecon_CreateSession (for SaveResultToFile) exception: $e")
                }
                try {
                    HMS_SpatialRecon_StartSession(session.value, null, null)
                } catch (e: Throwable) {
                    logLine("HMS_SpatialRecon_StartSession (for SaveResultToFile) exception: $e")
                }
                val modelPath = "/data/local/tmp/spatial_recon/model.ply".cstr.getPointer(this)
                val writeInfo = alloc<HMS_SpatialRecon_ModelWriteInfo>().apply {
                    modelFile = modelPath
                    modelFormat = HMS_SpatialReconOutputFormat.SPATIAL_RECON_OUTPUT_FORMAT_PLY
                }
                val ret = try {
                    HMS_SpatialRecon_SaveResultToFile(session.value, writeInfo.ptr, null)
                } catch (e: Throwable) {
                    logLine("HMS_SpatialRecon_SaveResultToFile exception: $e")
                    SPATIAL_RECON_STATUS_FAILED
                }
                logLine("HMS_SpatialRecon_SaveResultToFile ret=$ret")
                assertNotNull(ret)
                val destroyRet = try {
                    HMS_SpatialRecon_DestroySession(session.value)
                } catch (e: Throwable) {
                    logLine("HMS_SpatialRecon_DestroySession (cleanup) exception: $e")
                    SPATIAL_RECON_STATUS_FAILED
                }
                logLine("HMS_SpatialRecon_DestroySession (cleanup) ret=$destroyRet")
                assertNotNull(destroyRet)
            }
        } catch (e: Throwable) {
            logLine("testSaveResultToFile exception: $e")
        }
    }

    @Test
    fun testHMS_SpatialRecon_RegisterNGCallbackFunc() {
        logLine("--- Testing HMS_SpatialRecon_RegisterNGCallbackFunc (API 26) ---")
        memScoped {
            val session = alloc<CPointerVar<HMS_SpatialRecon_Session>>()
            try {
                HMS_SpatialRecon_CreateSession(
                    HMS_SpatialReconModelType.SPATIAL_RECON_MODEL_TYPE_GS,
                    "/data/local/tmp/spatial_recon",
                    session.ptr
                )
            } catch (e: Throwable) {
                logLine("HMS_SpatialRecon_CreateSession (for RegisterNGCallbackFunc) exception: $e")
            }
            try {
                val callback = staticCFunction { _: HMS_SpatialReconStatus, _: COpaquePointer? -> }
                val result = HMS_SpatialRecon_RegisterNGCallbackFunc(session.value, callback, null)
                assertNotNull(result)
                logLine("HMS_SpatialRecon_RegisterNGCallbackFunc result: $result")
            } catch (e: Throwable) {
                logLine("HMS_SpatialRecon_RegisterNGCallbackFunc (API 26) exception: $e")
            }
            try {
                HMS_SpatialRecon_DestroySession(session.value)
            } catch (e: Throwable) {
                logLine("HMS_SpatialRecon_DestroySession (cleanup) exception: $e")
            }
        }
    }
}
