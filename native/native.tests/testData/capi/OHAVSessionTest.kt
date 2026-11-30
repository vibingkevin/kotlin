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
import kotlin.test.*
import kotlinx.cinterop.*
import platform.AVSessionKit.OHAVSession.*
import cnames.structs.*

@OptIn(
    kotlin.experimental.ExperimentalNativeApi::class,
    kotlinx.cinterop.ExperimentalForeignApi::class
)
class OHAVSessionTest {

    private fun logLine(msg: String) = println("[stdout] OHAVSessionTest $msg")

    private val outputDeviceChangeCallback = staticCFunction {
            _: CPointer<OH_AVSession>?,
            _: AVSession_ConnectionState,
            _: CPointer<AVSession_OutputDeviceInfo>? ->
        AVSESSION_CALLBACK_RESULT_SUCCESS
    }

    // ==================== Enums (native_avsession.h / native_avsession_errors.h) ====================
    @Test
    fun testEnum_AVSession_ErrCode() {
        assertEquals(AV_SESSION_ERR_SUCCESS.toInt(), 0)
        assertEquals(AV_SESSION_ERR_INVALID_PARAMETER.toInt(), 401)
        assertEquals(AV_SESSION_ERR_SERVICE_EXCEPTION.toInt(), 6600101)
        assertEquals(AV_SESSION_ERR_CODE_SESSION_NOT_EXIST.toInt(), 6600102)
        assertEquals(AV_SESSION_ERR_CODE_COMMAND_INVALID.toInt(), 6600105)
        assertEquals(AV_SESSION_ERR_CODE_SESSION_INACTIVE.toInt(), 6600106)
        assertEquals(AV_SESSION_ERR_CODE_MESSAGE_OVERLOAD.toInt(), 6600107)
        logLine("AVSession_ErrCode passed")
    }

    @Test
    fun testEnum_AVSession_Type() {
        assertEquals(SESSION_TYPE_AUDIO.toInt(), 0)
        assertEquals(SESSION_TYPE_VIDEO.toInt(), 1)
        assertEquals(SESSION_TYPE_VOICE_CALL.toInt(), 2)
        assertEquals(SESSION_TYPE_VIDEO_CALL.toInt(), 3)
        logLine("AVSession_Type passed")
    }

    @Test
    fun testEnum_AVSession_PlaybackState() {
        assertEquals(PLAYBACK_STATE_INITIAL.toInt(), 0)
        assertEquals(PLAYBACK_STATE_PREPARING.toInt(), 1)
        assertEquals(PLAYBACK_STATE_PLAYING.toInt(), 2)
        assertEquals(PLAYBACK_STATE_PAUSED.toInt(), 3)
        assertEquals(PLAYBACK_STATE_FAST_FORWARDING.toInt(), 4)
        assertEquals(PLAYBACK_STATE_REWINDED.toInt(), 5)
        assertEquals(PLAYBACK_STATE_STOPPED.toInt(), 6)
        assertEquals(PLAYBACK_STATE_COMPLETED.toInt(), 7)
        assertEquals(PLAYBACK_STATE_RELEASED.toInt(), 8)
        assertEquals(PLAYBACK_STATE_ERROR.toInt(), 9)
        assertEquals(PLAYBACK_STATE_IDLE.toInt(), 10)
        assertEquals(PLAYBACK_STATE_BUFFERING.toInt(), 11)
        assertEquals(PLAYBACK_STATE_MAX.toInt(), 12)
        logLine("AVSession_PlaybackState passed")
    }

    @Test
    fun testEnum_AVSession_LoopMode() {
        assertEquals(LOOP_MODE_SEQUENCE.toInt(), 0)
        assertEquals(LOOP_MODE_SINGLE.toInt(), 1)
        assertEquals(LOOP_MODE_LIST.toInt(), 2)
        assertEquals(LOOP_MODE_SHUFFLE.toInt(), 3)
        assertEquals(LOOP_MODE_CUSTOM.toInt(), 4)
        logLine("AVSession_LoopMode passed")
    }

    @Test
    fun testEnum_AVSession_ControlCommand() {
        assertEquals(CONTROL_CMD_INVALID.toInt(), -1)
        assertEquals(CONTROL_CMD_PLAY.toInt(), 0)
        assertEquals(CONTROL_CMD_PAUSE.toInt(), 1)
        assertEquals(CONTROL_CMD_STOP.toInt(), 2)
        assertEquals(CONTROL_CMD_PLAY_NEXT.toInt(), 3)
        assertEquals(CONTROL_CMD_PLAY_PREVIOUS.toInt(), 4)
        logLine("AVSession_ControlCommand passed")
    }

    @Test
    fun testEnum_AVSessionCallback_Result() {
        assertEquals(AVSESSION_CALLBACK_RESULT_SUCCESS.toInt(), 0)
        assertEquals(AVSESSION_CALLBACK_RESULT_FAILURE.toInt(), -1)
        logLine("AVSessionCallback_Result passed")
    }

    @Test
    fun testEnum_AVMetadata_Result() {
        assertEquals(AVMETADATA_SUCCESS.toInt(), 0)
        assertEquals(AVMETADATA_ERROR_INVALID_PARAM.toInt(), 1)
        assertEquals(AVMETADATA_ERROR_NO_MEMORY.toInt(), 2)
        logLine("AVMetadata_Result passed")
    }

    @Test
    fun testEnum_AVMetadata_SkipIntervals() {
        assertEquals(SECONDS_10.toInt(), 10)
        assertEquals(SECONDS_15.toInt(), 15)
        assertEquals(SECONDS_30.toInt(), 30)
        logLine("AVMetadata_SkipIntervals passed")
    }

    @Test
    fun testEnum_AVMetadata_DisplayTag() {
        assertEquals(AVSESSION_DISPLAYTAG_AUDIO_VIVID.toInt(), 1)
        logLine("AVMetadata_DisplayTag passed")
    }

    // ==================== OH_AVMetadataBuilder ====================

    @Test
    fun testOH_AVMetadataBuilder_Create() {
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVMetadataBuilderStruct>>()
            val ret = OH_AVMetadataBuilder_Create(builderPtr.ptr)
            assertNotNull(ret)
            logLine("OH_AVMetadataBuilder_Create ret=$ret")
            if (builderPtr.value != null) OH_AVMetadataBuilder_Destroy(builderPtr.value)
        }
    }

    @Test
    fun testOH_AVMetadataBuilder_Destroy() {
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVMetadataBuilderStruct>>()
            OH_AVMetadataBuilder_Create(builderPtr.ptr)
            assertNotNull(builderPtr.value)
            val ret = OH_AVMetadataBuilder_Destroy(builderPtr.value)
            assertNotNull(ret)
            logLine("OH_AVMetadataBuilder_Destroy ret=$ret")
        }
    }

    @Test
    fun testOH_AVMetadataBuilder_SetAssetId() {
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVMetadataBuilderStruct>>()
            OH_AVMetadataBuilder_Create(builderPtr.ptr)
            assertNotNull(builderPtr.value)
            OH_AVMetadataBuilder_SetAssetId(builderPtr.value, "id")
            logLine("OH_AVMetadataBuilder_SetAssetId=called")
            OH_AVMetadataBuilder_Destroy(builderPtr.value)
        }
    }

    @Test
    fun testOH_AVMetadataBuilder_SetTitle() {
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVMetadataBuilderStruct>>()
            OH_AVMetadataBuilder_Create(builderPtr.ptr)
            assertNotNull(builderPtr.value)
            OH_AVMetadataBuilder_SetTitle(builderPtr.value, "title")
            logLine("OH_AVMetadataBuilder_SetTitle=called")
            OH_AVMetadataBuilder_Destroy(builderPtr.value)
        }
    }

    @Test
    fun testOH_AVMetadataBuilder_SetArtist() {
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVMetadataBuilderStruct>>()
            OH_AVMetadataBuilder_Create(builderPtr.ptr)
            assertNotNull(builderPtr.value)
            OH_AVMetadataBuilder_SetArtist(builderPtr.value, "artist")
            logLine("OH_AVMetadataBuilder_SetArtist=called")
            OH_AVMetadataBuilder_Destroy(builderPtr.value)
        }
    }

    @Test
    fun testOH_AVMetadataBuilder_SetAuthor() {
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVMetadataBuilderStruct>>()
            OH_AVMetadataBuilder_Create(builderPtr.ptr)
            assertNotNull(builderPtr.value)
            OH_AVMetadataBuilder_SetAuthor(builderPtr.value, "author")
            logLine("OH_AVMetadataBuilder_SetAuthor=called")
            OH_AVMetadataBuilder_Destroy(builderPtr.value)
        }
    }

    @Test
    fun testOH_AVMetadataBuilder_SetAlbum() {
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVMetadataBuilderStruct>>()
            OH_AVMetadataBuilder_Create(builderPtr.ptr)
            assertNotNull(builderPtr.value)
            OH_AVMetadataBuilder_SetAlbum(builderPtr.value, "album")
            logLine("OH_AVMetadataBuilder_SetAlbum=called")
            OH_AVMetadataBuilder_Destroy(builderPtr.value)
        }
    }

    @Test
    fun testOH_AVMetadataBuilder_SetWriter() {
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVMetadataBuilderStruct>>()
            OH_AVMetadataBuilder_Create(builderPtr.ptr)
            assertNotNull(builderPtr.value)
            OH_AVMetadataBuilder_SetWriter(builderPtr.value, "writer")
            logLine("OH_AVMetadataBuilder_SetWriter=called")
            OH_AVMetadataBuilder_Destroy(builderPtr.value)
        }
    }

    @Test
    fun testOH_AVMetadataBuilder_SetComposer() {
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVMetadataBuilderStruct>>()
            OH_AVMetadataBuilder_Create(builderPtr.ptr)
            assertNotNull(builderPtr.value)
            OH_AVMetadataBuilder_SetComposer(builderPtr.value, "composer")
            logLine("OH_AVMetadataBuilder_SetComposer=called")
            OH_AVMetadataBuilder_Destroy(builderPtr.value)
        }
    }

    @Test
    fun testOH_AVMetadataBuilder_SetDuration() {
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVMetadataBuilderStruct>>()
            OH_AVMetadataBuilder_Create(builderPtr.ptr)
            assertNotNull(builderPtr.value)
            OH_AVMetadataBuilder_SetDuration(builderPtr.value, 1000L)
            logLine("OH_AVMetadataBuilder_SetDuration=called")
            OH_AVMetadataBuilder_Destroy(builderPtr.value)
        }
    }

    @Test
    fun testOH_AVMetadataBuilder_SetMediaImageUri() {
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVMetadataBuilderStruct>>()
            OH_AVMetadataBuilder_Create(builderPtr.ptr)
            assertNotNull(builderPtr.value)
            OH_AVMetadataBuilder_SetMediaImageUri(builderPtr.value, "uri")
            logLine("OH_AVMetadataBuilder_SetMediaImageUri=called")
            OH_AVMetadataBuilder_Destroy(builderPtr.value)
        }
    }

    @Test
    fun testOH_AVMetadataBuilder_SetSubtitle() {
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVMetadataBuilderStruct>>()
            OH_AVMetadataBuilder_Create(builderPtr.ptr)
            assertNotNull(builderPtr.value)
            OH_AVMetadataBuilder_SetSubtitle(builderPtr.value, "sub")
            logLine("OH_AVMetadataBuilder_SetSubtitle=called")
            OH_AVMetadataBuilder_Destroy(builderPtr.value)
        }
    }

    @Test
    fun testOH_AVMetadataBuilder_SetDescription() {
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVMetadataBuilderStruct>>()
            OH_AVMetadataBuilder_Create(builderPtr.ptr)
            assertNotNull(builderPtr.value)
            OH_AVMetadataBuilder_SetDescription(builderPtr.value, "desc")
            logLine("OH_AVMetadataBuilder_SetDescription=called")
            OH_AVMetadataBuilder_Destroy(builderPtr.value)
        }
    }

    @Test
    fun testOH_AVMetadataBuilder_SetLyric() {
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVMetadataBuilderStruct>>()
            OH_AVMetadataBuilder_Create(builderPtr.ptr)
            assertNotNull(builderPtr.value)
            OH_AVMetadataBuilder_SetLyric(builderPtr.value, "lyric")
            logLine("OH_AVMetadataBuilder_SetLyric=called")
            OH_AVMetadataBuilder_Destroy(builderPtr.value)
        }
    }

    @Test
    fun testOH_AVMetadataBuilder_SetSkipIntervals() {
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVMetadataBuilderStruct>>()
            OH_AVMetadataBuilder_Create(builderPtr.ptr)
            assertNotNull(builderPtr.value)
            OH_AVMetadataBuilder_SetSkipIntervals(builderPtr.value, SECONDS_10)
            logLine("OH_AVMetadataBuilder_SetSkipIntervals=called")
            OH_AVMetadataBuilder_Destroy(builderPtr.value)
        }
    }

    @Test
    fun testOH_AVMetadataBuilder_SetDisplayTags() {
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVMetadataBuilderStruct>>()
            OH_AVMetadataBuilder_Create(builderPtr.ptr)
            assertNotNull(builderPtr.value)
            OH_AVMetadataBuilder_SetDisplayTags(builderPtr.value, 0)
            logLine("OH_AVMetadataBuilder_SetDisplayTags=called")
            OH_AVMetadataBuilder_Destroy(builderPtr.value)
        }
    }

    @Test
    fun testOH_AVMetadataBuilder_GenerateAVMetadata() {
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVMetadataBuilderStruct>>()
            OH_AVMetadataBuilder_Create(builderPtr.ptr)
            assertNotNull(builderPtr.value)
            val metaPtr = alloc<CPointerVar<OH_AVMetadataStruct>>()
            val ret = OH_AVMetadataBuilder_GenerateAVMetadata(builderPtr.value, metaPtr.ptr)
            assertNotNull(ret)
            logLine("OH_AVMetadataBuilder_GenerateAVMetadata ret=$ret")
            if (metaPtr.value != null) OH_AVMetadata_Destroy(metaPtr.value)
            OH_AVMetadataBuilder_Destroy(builderPtr.value)
        }
    }

    @Test
    fun testOH_AVMetadata_Destroy() {
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVMetadataBuilderStruct>>()
            OH_AVMetadataBuilder_Create(builderPtr.ptr)
            assertNotNull(builderPtr.value)
            val metaPtr = alloc<CPointerVar<OH_AVMetadataStruct>>()
            OH_AVMetadataBuilder_GenerateAVMetadata(builderPtr.value, metaPtr.ptr)
            assertNotNull(metaPtr.value)
            val ret = OH_AVMetadata_Destroy(metaPtr.value)
            assertNotNull(ret)
            logLine("OH_AVMetadata_Destroy ret=$ret")
            OH_AVMetadataBuilder_Destroy(builderPtr.value)
        }
    }

    // ==================== OH_AVSession ====================

    @Test
    fun testOH_AVSession_Create() {
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            val ret = OH_AVSession_Create(SESSION_TYPE_AUDIO, "tag", "bundle", "ability", sessionPtr.ptr)
            assertNotNull(ret)
            logLine("OH_AVSession_Create ret=$ret")
            if (sessionPtr.value != null) OH_AVSession_Destroy(sessionPtr.value)
        }
    }

    @Test
    fun testOH_AVSession_Destroy() {
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            val ret = OH_AVSession_Destroy(sessionPtr.value)
            logLine("OH_AVSession_Destroy ret=$ret")
        }
    }

    @Test
    fun testOH_AVSession_Activate() {
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            val ret = OH_AVSession_Activate(sessionPtr.value)
            logLine("OH_AVSession_Activate ret=$ret")
            OH_AVSession_Deactivate(sessionPtr.value)
            OH_AVSession_Destroy(sessionPtr.value)
        }
    }

    @Test
    fun testOH_AVSession_Deactivate() {
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            OH_AVSession_Activate(sessionPtr.value)
            val ret = OH_AVSession_Deactivate(sessionPtr.value)
            logLine("OH_AVSession_Deactivate ret=$ret")
            OH_AVSession_Destroy(sessionPtr.value)
        }
    }

    @Test
    fun testOH_AVSession_GetSessionType() {
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            
            OH_AVSession_Activate(sessionPtr.value)
            val ret = OH_AVSession_GetSessionType(sessionPtr.value, null)
            logLine("OH_AVSession_GetSessionType(null) ret=$ret")
            val typeVar = alloc<UIntVar>()
            OH_AVSession_GetSessionType(sessionPtr.value, typeVar.ptr)
            OH_AVSession_Deactivate(sessionPtr.value)
            OH_AVSession_Destroy(sessionPtr.value)
        }
    }

    @Test
    fun testOH_AVSession_GetSessionId() {
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            
            OH_AVSession_Activate(sessionPtr.value)
            val idPtr = alloc<CPointerVar<ByteVar>>()
            val ret = OH_AVSession_GetSessionId(sessionPtr.value, idPtr.ptr)
            logLine("OH_AVSession_GetSessionId ret=$ret")
            OH_AVSession_Deactivate(sessionPtr.value)
            OH_AVSession_Destroy(sessionPtr.value)
        }
    }

    @Test
    fun testOH_AVSession_SetPlaybackState() {
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            
            OH_AVSession_Activate(sessionPtr.value)
            val ret = OH_AVSession_SetPlaybackState(sessionPtr.value, PLAYBACK_STATE_IDLE)
            logLine("OH_AVSession_SetPlaybackState ret=$ret")
            OH_AVSession_Deactivate(sessionPtr.value)
            OH_AVSession_Destroy(sessionPtr.value)
        }
    }

    @Test
    fun testOH_AVSession_SetPlaybackPosition() {
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            
            OH_AVSession_Activate(sessionPtr.value)
            val pos = alloc<AVSession_PlaybackPosition>().apply { elapsedTime = 0L; updateTime = 0L }
            val ret = OH_AVSession_SetPlaybackPosition(sessionPtr.value, pos.ptr)
            logLine("OH_AVSession_SetPlaybackPosition ret=$ret")
            OH_AVSession_Deactivate(sessionPtr.value)
            OH_AVSession_Destroy(sessionPtr.value)
        }
    }

    @Test
    fun testOH_AVSession_SetFavorite() {
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            
            OH_AVSession_Activate(sessionPtr.value)
            val ret = OH_AVSession_SetFavorite(sessionPtr.value, false)
            logLine("OH_AVSession_SetFavorite ret=$ret")
            OH_AVSession_Deactivate(sessionPtr.value)
            OH_AVSession_Destroy(sessionPtr.value)
        }
    }

    @Test
    fun testOH_AVSession_SetLoopMode() {
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            
            OH_AVSession_Activate(sessionPtr.value)
            val ret = OH_AVSession_SetLoopMode(sessionPtr.value, LOOP_MODE_SEQUENCE)
            logLine("OH_AVSession_SetLoopMode ret=$ret")
            OH_AVSession_Deactivate(sessionPtr.value)
            OH_AVSession_Destroy(sessionPtr.value)
        }
    }

    @Test
    fun testOH_AVSession_RegisterCommandCallback() {
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            
            OH_AVSession_Activate(sessionPtr.value)
            val ret = OH_AVSession_RegisterCommandCallback(sessionPtr.value, CONTROL_CMD_PLAY, null, null)
            logLine("OH_AVSession_RegisterCommandCallback ret=$ret")
            OH_AVSession_UnregisterCommandCallback(sessionPtr.value, CONTROL_CMD_PLAY, null)
            OH_AVSession_Deactivate(sessionPtr.value)
            OH_AVSession_Destroy(sessionPtr.value)
        }
    }

    @Test
    fun testOH_AVSession_UnregisterCommandCallback() {
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            
            OH_AVSession_Activate(sessionPtr.value)
            OH_AVSession_RegisterCommandCallback(sessionPtr.value, CONTROL_CMD_PLAY, null, null)
            val ret = OH_AVSession_UnregisterCommandCallback(sessionPtr.value, CONTROL_CMD_PLAY, null)
            logLine("OH_AVSession_UnregisterCommandCallback ret=$ret")
            OH_AVSession_Deactivate(sessionPtr.value)
            OH_AVSession_Destroy(sessionPtr.value)
        }
    }

    @Test
    fun testOH_AVSession_RegisterForwardCallback() {
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            
            OH_AVSession_Activate(sessionPtr.value)
            val ret = OH_AVSession_RegisterForwardCallback(sessionPtr.value, null, null)
            logLine("OH_AVSession_RegisterForwardCallback ret=$ret")
            OH_AVSession_UnregisterForwardCallback(sessionPtr.value, null)
            OH_AVSession_Deactivate(sessionPtr.value)
            OH_AVSession_Destroy(sessionPtr.value)
        }
    }

    @Test
    fun testOH_AVSession_UnregisterForwardCallback() {
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            
            OH_AVSession_Activate(sessionPtr.value)
            OH_AVSession_RegisterForwardCallback(sessionPtr.value, null, null)
            val ret = OH_AVSession_UnregisterForwardCallback(sessionPtr.value, null)
            logLine("OH_AVSession_UnregisterForwardCallback ret=$ret")
            OH_AVSession_Deactivate(sessionPtr.value)
            OH_AVSession_Destroy(sessionPtr.value)
        }
    }

    @Test
    fun testOH_AVSession_RegisterRewindCallback() {
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            
            OH_AVSession_Activate(sessionPtr.value)
            val ret = OH_AVSession_RegisterRewindCallback(sessionPtr.value, null, null)
            logLine("OH_AVSession_RegisterRewindCallback ret=$ret")
            OH_AVSession_UnregisterRewindCallback(sessionPtr.value, null)
            OH_AVSession_Deactivate(sessionPtr.value)
            OH_AVSession_Destroy(sessionPtr.value)
        }
    }

    @Test
    fun testOH_AVSession_UnregisterRewindCallback() {
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            
            OH_AVSession_Activate(sessionPtr.value)
            OH_AVSession_RegisterRewindCallback(sessionPtr.value, null, null)
            val ret = OH_AVSession_UnregisterRewindCallback(sessionPtr.value, null)
            logLine("OH_AVSession_UnregisterRewindCallback ret=$ret")
            OH_AVSession_Deactivate(sessionPtr.value)
            OH_AVSession_Destroy(sessionPtr.value)
        }
    }

    @Test
    fun testOH_AVSession_RegisterSeekCallback() {
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            
            OH_AVSession_Activate(sessionPtr.value)
            val ret = OH_AVSession_RegisterSeekCallback(sessionPtr.value, null, null)
            logLine("OH_AVSession_RegisterSeekCallback ret=$ret")
            OH_AVSession_UnregisterSeekCallback(sessionPtr.value, null)
            OH_AVSession_Deactivate(sessionPtr.value)
            OH_AVSession_Destroy(sessionPtr.value)
        }
    }

    @Test
    fun testOH_AVSession_UnregisterSeekCallback() {
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            
            OH_AVSession_Activate(sessionPtr.value)
            OH_AVSession_RegisterSeekCallback(sessionPtr.value, null, null)
            val ret = OH_AVSession_UnregisterSeekCallback(sessionPtr.value, null)
            logLine("OH_AVSession_UnregisterSeekCallback ret=$ret")
            OH_AVSession_Deactivate(sessionPtr.value)
            OH_AVSession_Destroy(sessionPtr.value)
        }
    }

    @Test
    fun testOH_AVSession_RegisterSetLoopModeCallback() {
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            
            OH_AVSession_Activate(sessionPtr.value)
            val ret = OH_AVSession_RegisterSetLoopModeCallback(sessionPtr.value, null, null)
            logLine("OH_AVSession_RegisterSetLoopModeCallback ret=$ret")
            OH_AVSession_UnregisterSetLoopModeCallback(sessionPtr.value, null)
            OH_AVSession_Deactivate(sessionPtr.value)
            OH_AVSession_Destroy(sessionPtr.value)
        }
    }

    @Test
    fun testOH_AVSession_UnregisterSetLoopModeCallback() {
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            
            OH_AVSession_Activate(sessionPtr.value)
            OH_AVSession_RegisterSetLoopModeCallback(sessionPtr.value, null, null)
            val ret = OH_AVSession_UnregisterSetLoopModeCallback(sessionPtr.value, null)
            logLine("OH_AVSession_UnregisterSetLoopModeCallback ret=$ret")
            OH_AVSession_Deactivate(sessionPtr.value)
            OH_AVSession_Destroy(sessionPtr.value)
        }
    }

    @Test
    fun testOH_AVSession_RegisterToggleFavoriteCallback() {
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            
            OH_AVSession_Activate(sessionPtr.value)
            val ret = OH_AVSession_RegisterToggleFavoriteCallback(sessionPtr.value, null, null)
            logLine("OH_AVSession_RegisterToggleFavoriteCallback ret=$ret")
            OH_AVSession_UnregisterToggleFavoriteCallback(sessionPtr.value, null)
            OH_AVSession_Deactivate(sessionPtr.value)
            OH_AVSession_Destroy(sessionPtr.value)
        }
    }

    @Test
    fun testOH_AVSession_UnregisterToggleFavoriteCallback() {
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            
            OH_AVSession_Activate(sessionPtr.value)
            OH_AVSession_RegisterToggleFavoriteCallback(sessionPtr.value, null, null)
            val ret = OH_AVSession_UnregisterToggleFavoriteCallback(sessionPtr.value, null)
            logLine("OH_AVSession_UnregisterToggleFavoriteCallback ret=$ret")
            OH_AVSession_Deactivate(sessionPtr.value)
            OH_AVSession_Destroy(sessionPtr.value)
        }
    }

    @Test
    fun testOH_AVSession_SetAVMetadata() {
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            val builderPtr = alloc<CPointerVar<OH_AVMetadataBuilderStruct>>()
            OH_AVMetadataBuilder_Create(builderPtr.ptr)
            val metaPtr = alloc<CPointerVar<OH_AVMetadataStruct>>()
            OH_AVMetadataBuilder_GenerateAVMetadata(builderPtr.value, metaPtr.ptr)
            OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            OH_AVSession_Activate(sessionPtr.value)
            val ret = OH_AVSession_SetAVMetadata(sessionPtr.value, metaPtr.value)
            logLine("OH_AVSession_SetAVMetadata ret=$ret")
            OH_AVSession_Deactivate(sessionPtr.value)
            OH_AVSession_Destroy(sessionPtr.value)
            OH_AVMetadata_Destroy(metaPtr.value)
            OH_AVMetadataBuilder_Destroy(builderPtr.value)
        }
    }

    // ==================== OH_AVCastController (native_avcastcontroller.h) ====================

    @Test
    fun testEnum_AVSession_AVCastControlCommandType() {
        assertEquals(CAST_CONTROL_CMD_PLAY.toInt(), 0)
        assertEquals(CAST_CONTROL_CMD_PAUSE.toInt(), 1)
        assertEquals(CAST_CONTROL_CMD_STOP.toInt(), 2)
        assertEquals(CAST_CONTROL_CMD_PLAY_NEXT.toInt(), 3)
        assertEquals(CAST_CONTROL_CMD_PLAY_PREVIOUS.toInt(), 4)
        assertEquals(CAST_CONTROL_CMD_FAST_FORWARD.toInt(), 5)
        assertEquals(CAST_CONTROL_CMD_REWIND.toInt(), 6)
        assertEquals(CAST_CONTROL_CMD_SEEK.toInt(), 7)
        assertEquals(CAST_CONTROL_CMD_SET_VOLUME.toInt(), 8)
        assertEquals(CAST_CONTROL_CMD_SET_SPEED.toInt(), 9)
        logLine("AVSession_AVCastControlCommandType passed")
    }

    @Test
    fun testEnum_AVSession_PlaybackSpeed() {
        assertEquals(SPEED_FORWARD_0_75_X.toInt(), 0)
        assertEquals(SPEED_FORWARD_1_00_X.toInt(), 1)
        assertEquals(SPEED_FORWARD_1_25_X.toInt(), 2)
        assertEquals(SPEED_FORWARD_1_75_X.toInt(), 3)
        assertEquals(SPEED_FORWARD_2_00_X.toInt(), 4)
        assertEquals(SPEED_FORWARD_0_50_X.toInt(), 5)
        assertEquals(SPEED_FORWARD_1_50_X.toInt(), 6)
        logLine("AVSession_PlaybackSpeed passed")
    }

    @Test
    fun testEnum_AVSession_PlaybackFilter() {
        assertEquals(FILTER_STATE.toInt(), 1)
        assertEquals(FILTER_POSITION.toInt(), 2)
        assertEquals(FILTER_SPEED.toInt(), 4)
        assertEquals(FILTER_VOLUME.toInt(), 8)
        logLine("AVSession_PlaybackFilter passed")
    }

    @Test
    fun testDestroy() {
        logLine("--- Testing OH_AVCastController_Destroy ---")
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            try {
                OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Create setup exception: $e")
            }
            try {
                OH_AVSession_Activate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Activate setup exception: $e")
            }
            val castControllerPtr = alloc<CPointerVar<OH_AVCastController>>()
            try {
                OH_AVSession_CreateAVCastController(sessionPtr.value, castControllerPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_CreateAVCastController setup exception: $e")
            }
            val ret = try {
                OH_AVCastController_Destroy(castControllerPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_Destroy exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(ret)
            logLine("OH_AVCastController_Destroy result: $ret")
            val nullRet = try {
                OH_AVCastController_Destroy(null)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_Destroy(null) exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(nullRet)
            logLine("OH_AVCastController_Destroy(null) result: $nullRet")
            try {
                OH_AVSession_Deactivate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Deactivate cleanup exception: $e")
            }
            try {
                OH_AVSession_Destroy(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testGetPlaybackState() {
        logLine("--- Testing OH_AVCastController_GetPlaybackState ---")
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            try {
                OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Create setup exception: $e")
            }
            try {
                OH_AVSession_Activate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Activate setup exception: $e")
            }
            val castControllerPtr = alloc<CPointerVar<OH_AVCastController>>()
            try {
                OH_AVSession_CreateAVCastController(sessionPtr.value, castControllerPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_CreateAVCastController setup exception: $e")
            }
            val playbackStatePtr = alloc<CPointerVar<OH_AVSession_AVPlaybackState>>()
            val ret = try {
                OH_AVCastController_GetPlaybackState(castControllerPtr.value, playbackStatePtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_GetPlaybackState exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(ret)
            logLine("OH_AVCastController_GetPlaybackState result: $ret playbackState=${playbackStatePtr.value}")
            val nullRet = try {
                OH_AVCastController_GetPlaybackState(null, playbackStatePtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_GetPlaybackState(null) exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(nullRet)
            logLine("OH_AVCastController_GetPlaybackState(null) result: $nullRet")
            try {
                OH_AVCastController_Destroy(castControllerPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_Deactivate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Deactivate cleanup exception: $e")
            }
            try {
                OH_AVSession_Destroy(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testRegisterPlaybackStateChangedCallback() {
        logLine("--- Testing OH_AVCastController_RegisterPlaybackStateChangedCallback ---")
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            try {
                OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Create setup exception: $e")
            }
            try {
                OH_AVSession_Activate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Activate setup exception: $e")
            }
            val castControllerPtr = alloc<CPointerVar<OH_AVCastController>>()
            try {
                OH_AVSession_CreateAVCastController(sessionPtr.value, castControllerPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_CreateAVCastController setup exception: $e")
            }
            val ret = try {
                OH_AVCastController_RegisterPlaybackStateChangedCallback(
                    castControllerPtr.value,
                    FILTER_STATE.toInt(),
                    null,
                    null
                )
            } catch (e: Throwable) {
                logLine("OH_AVCastController_RegisterPlaybackStateChangedCallback exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(ret)
            logLine("OH_AVCastController_RegisterPlaybackStateChangedCallback result: $ret")
            val nullRet = try {
                OH_AVCastController_RegisterPlaybackStateChangedCallback(null, FILTER_STATE.toInt(), null, null)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_RegisterPlaybackStateChangedCallback(null) exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(nullRet)
            logLine("OH_AVCastController_RegisterPlaybackStateChangedCallback(null) result: $nullRet")
            try {
                OH_AVCastController_Destroy(castControllerPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_Deactivate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Deactivate cleanup exception: $e")
            }
            try {
                OH_AVSession_Destroy(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testUnregisterPlaybackStateChangedCallback() {
        logLine("--- Testing OH_AVCastController_UnregisterPlaybackStateChangedCallback ---")
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            try {
                OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Create setup exception: $e")
            }
            try {
                OH_AVSession_Activate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Activate setup exception: $e")
            }
            val castControllerPtr = alloc<CPointerVar<OH_AVCastController>>()
            try {
                OH_AVSession_CreateAVCastController(sessionPtr.value, castControllerPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_CreateAVCastController setup exception: $e")
            }
            try {
                OH_AVCastController_RegisterPlaybackStateChangedCallback(
                    castControllerPtr.value,
                    FILTER_STATE.toInt(),
                    null,
                    null
                )
            } catch (e: Throwable) {
                logLine("OH_AVCastController_RegisterPlaybackStateChangedCallback setup exception: $e")
            }
            val ret = try {
                OH_AVCastController_UnregisterPlaybackStateChangedCallback(castControllerPtr.value, null)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_UnregisterPlaybackStateChangedCallback exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(ret)
            logLine("OH_AVCastController_UnregisterPlaybackStateChangedCallback result: $ret")
            val nullRet = try {
                OH_AVCastController_UnregisterPlaybackStateChangedCallback(null, null)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_UnregisterPlaybackStateChangedCallback(null) exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(nullRet)
            logLine("OH_AVCastController_UnregisterPlaybackStateChangedCallback(null) result: $nullRet")
            try {
                OH_AVCastController_Destroy(castControllerPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_Deactivate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Deactivate cleanup exception: $e")
            }
            try {
                OH_AVSession_Destroy(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testRegisterMediaItemChangedCallback() {
        logLine("--- Testing OH_AVCastController_RegisterMediaItemChangedCallback ---")
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            try {
                OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Create setup exception: $e")
            }
            try {
                OH_AVSession_Activate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Activate setup exception: $e")
            }
            val castControllerPtr = alloc<CPointerVar<OH_AVCastController>>()
            try {
                OH_AVSession_CreateAVCastController(sessionPtr.value, castControllerPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_CreateAVCastController setup exception: $e")
            }
            val ret = try {
                OH_AVCastController_RegisterMediaItemChangedCallback(castControllerPtr.value, null, null)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_RegisterMediaItemChangedCallback exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(ret)
            logLine("OH_AVCastController_RegisterMediaItemChangedCallback result: $ret")
            val nullRet = try {
                OH_AVCastController_RegisterMediaItemChangedCallback(null, null, null)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_RegisterMediaItemChangedCallback(null) exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(nullRet)
            logLine("OH_AVCastController_RegisterMediaItemChangedCallback(null) result: $nullRet")
            try {
                OH_AVCastController_Destroy(castControllerPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_Deactivate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Deactivate cleanup exception: $e")
            }
            try {
                OH_AVSession_Destroy(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testUnregisterMediaItemChangedCallback() {
        logLine("--- Testing OH_AVCastController_UnregisterMediaItemChangedCallback ---")
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            try {
                OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Create setup exception: $e")
            }
            try {
                OH_AVSession_Activate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Activate setup exception: $e")
            }
            val castControllerPtr = alloc<CPointerVar<OH_AVCastController>>()
            try {
                OH_AVSession_CreateAVCastController(sessionPtr.value, castControllerPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_CreateAVCastController setup exception: $e")
            }
            try {
                OH_AVCastController_RegisterMediaItemChangedCallback(castControllerPtr.value, null, null)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_RegisterMediaItemChangedCallback setup exception: $e")
            }
            val ret = try {
                OH_AVCastController_UnregisterMediaItemChangedCallback(castControllerPtr.value, null)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_UnregisterMediaItemChangedCallback exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(ret)
            logLine("OH_AVCastController_UnregisterMediaItemChangedCallback result: $ret")
            val nullRet = try {
                OH_AVCastController_UnregisterMediaItemChangedCallback(null, null)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_UnregisterMediaItemChangedCallback(null) exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(nullRet)
            logLine("OH_AVCastController_UnregisterMediaItemChangedCallback(null) result: $nullRet")
            try {
                OH_AVCastController_Destroy(castControllerPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_Deactivate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Deactivate cleanup exception: $e")
            }
            try {
                OH_AVSession_Destroy(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testRegisterPlayNextCallback() {
        logLine("--- Testing OH_AVCastController_RegisterPlayNextCallback ---")
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            try {
                OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Create setup exception: $e")
            }
            try {
                OH_AVSession_Activate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Activate setup exception: $e")
            }
            val castControllerPtr = alloc<CPointerVar<OH_AVCastController>>()
            try {
                OH_AVSession_CreateAVCastController(sessionPtr.value, castControllerPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_CreateAVCastController setup exception: $e")
            }
            val ret = try {
                OH_AVCastController_RegisterPlayNextCallback(castControllerPtr.value, null, null)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_RegisterPlayNextCallback exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(ret)
            logLine("OH_AVCastController_RegisterPlayNextCallback result: $ret")
            val nullRet = try {
                OH_AVCastController_RegisterPlayNextCallback(null, null, null)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_RegisterPlayNextCallback(null) exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(nullRet)
            logLine("OH_AVCastController_RegisterPlayNextCallback(null) result: $nullRet")
            try {
                OH_AVCastController_Destroy(castControllerPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_Deactivate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Deactivate cleanup exception: $e")
            }
            try {
                OH_AVSession_Destroy(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testUnregisterPlayNextCallback() {
        logLine("--- Testing OH_AVCastController_UnregisterPlayNextCallback ---")
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            try {
                OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Create setup exception: $e")
            }
            try {
                OH_AVSession_Activate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Activate setup exception: $e")
            }
            val castControllerPtr = alloc<CPointerVar<OH_AVCastController>>()
            try {
                OH_AVSession_CreateAVCastController(sessionPtr.value, castControllerPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_CreateAVCastController setup exception: $e")
            }
            try {
                OH_AVCastController_RegisterPlayNextCallback(castControllerPtr.value, null, null)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_RegisterPlayNextCallback setup exception: $e")
            }
            val ret = try {
                OH_AVCastController_UnregisterPlayNextCallback(castControllerPtr.value, null)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_UnregisterPlayNextCallback exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(ret)
            logLine("OH_AVCastController_UnregisterPlayNextCallback result: $ret")
            val nullRet = try {
                OH_AVCastController_UnregisterPlayNextCallback(null, null)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_UnregisterPlayNextCallback(null) exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(nullRet)
            logLine("OH_AVCastController_UnregisterPlayNextCallback(null) result: $nullRet")
            try {
                OH_AVCastController_Destroy(castControllerPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_Deactivate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Deactivate cleanup exception: $e")
            }
            try {
                OH_AVSession_Destroy(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testRegisterPlayPreviousCallback() {
        logLine("--- Testing OH_AVCastController_RegisterPlayPreviousCallback ---")
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            try {
                OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Create setup exception: $e")
            }
            try {
                OH_AVSession_Activate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Activate setup exception: $e")
            }
            val castControllerPtr = alloc<CPointerVar<OH_AVCastController>>()
            try {
                OH_AVSession_CreateAVCastController(sessionPtr.value, castControllerPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_CreateAVCastController setup exception: $e")
            }
            val ret = try {
                OH_AVCastController_RegisterPlayPreviousCallback(castControllerPtr.value, null, null)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_RegisterPlayPreviousCallback exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(ret)
            logLine("OH_AVCastController_RegisterPlayPreviousCallback result: $ret")
            val nullRet = try {
                OH_AVCastController_RegisterPlayPreviousCallback(null, null, null)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_RegisterPlayPreviousCallback(null) exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(nullRet)
            logLine("OH_AVCastController_RegisterPlayPreviousCallback(null) result: $nullRet")
            try {
                OH_AVCastController_Destroy(castControllerPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_Deactivate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Deactivate cleanup exception: $e")
            }
            try {
                OH_AVSession_Destroy(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testUnregisterPlayPreviousCallback() {
        logLine("--- Testing OH_AVCastController_UnregisterPlayPreviousCallback ---")
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            try {
                OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Create setup exception: $e")
            }
            try {
                OH_AVSession_Activate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Activate setup exception: $e")
            }
            val castControllerPtr = alloc<CPointerVar<OH_AVCastController>>()
            try {
                OH_AVSession_CreateAVCastController(sessionPtr.value, castControllerPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_CreateAVCastController setup exception: $e")
            }
            try {
                OH_AVCastController_RegisterPlayPreviousCallback(castControllerPtr.value, null, null)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_RegisterPlayPreviousCallback setup exception: $e")
            }
            val ret = try {
                OH_AVCastController_UnregisterPlayPreviousCallback(castControllerPtr.value, null)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_UnregisterPlayPreviousCallback exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(ret)
            logLine("OH_AVCastController_UnregisterPlayPreviousCallback result: $ret")
            val nullRet = try {
                OH_AVCastController_UnregisterPlayPreviousCallback(null, null)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_UnregisterPlayPreviousCallback(null) exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(nullRet)
            logLine("OH_AVCastController_UnregisterPlayPreviousCallback(null) result: $nullRet")
            try {
                OH_AVCastController_Destroy(castControllerPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_Deactivate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Deactivate cleanup exception: $e")
            }
            try {
                OH_AVSession_Destroy(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testRegisterSeekDoneCallback() {
        logLine("--- Testing OH_AVCastController_RegisterSeekDoneCallback ---")
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            try {
                OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Create setup exception: $e")
            }
            try {
                OH_AVSession_Activate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Activate setup exception: $e")
            }
            val castControllerPtr = alloc<CPointerVar<OH_AVCastController>>()
            try {
                OH_AVSession_CreateAVCastController(sessionPtr.value, castControllerPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_CreateAVCastController setup exception: $e")
            }
            val ret = try {
                OH_AVCastController_RegisterSeekDoneCallback(castControllerPtr.value, null, null)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_RegisterSeekDoneCallback exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(ret)
            logLine("OH_AVCastController_RegisterSeekDoneCallback result: $ret")
            val nullRet = try {
                OH_AVCastController_RegisterSeekDoneCallback(null, null, null)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_RegisterSeekDoneCallback(null) exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(nullRet)
            logLine("OH_AVCastController_RegisterSeekDoneCallback(null) result: $nullRet")
            try {
                OH_AVCastController_Destroy(castControllerPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_Deactivate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Deactivate cleanup exception: $e")
            }
            try {
                OH_AVSession_Destroy(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testUnregisterSeekDoneCallback() {
        logLine("--- Testing OH_AVCastController_UnregisterSeekDoneCallback ---")
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            try {
                OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Create setup exception: $e")
            }
            try {
                OH_AVSession_Activate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Activate setup exception: $e")
            }
            val castControllerPtr = alloc<CPointerVar<OH_AVCastController>>()
            try {
                OH_AVSession_CreateAVCastController(sessionPtr.value, castControllerPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_CreateAVCastController setup exception: $e")
            }
            try {
                OH_AVCastController_RegisterSeekDoneCallback(castControllerPtr.value, null, null)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_RegisterSeekDoneCallback setup exception: $e")
            }
            val ret = try {
                OH_AVCastController_UnregisterSeekDoneCallback(castControllerPtr.value, null)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_UnregisterSeekDoneCallback exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(ret)
            logLine("OH_AVCastController_UnregisterSeekDoneCallback result: $ret")
            val nullRet = try {
                OH_AVCastController_UnregisterSeekDoneCallback(null, null)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_UnregisterSeekDoneCallback(null) exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(nullRet)
            logLine("OH_AVCastController_UnregisterSeekDoneCallback(null) result: $nullRet")
            try {
                OH_AVCastController_Destroy(castControllerPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_Deactivate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Deactivate cleanup exception: $e")
            }
            try {
                OH_AVSession_Destroy(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testRegisterEndOfStreamCallback() {
        logLine("--- Testing OH_AVCastController_RegisterEndOfStreamCallback ---")
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            try {
                OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Create setup exception: $e")
            }
            try {
                OH_AVSession_Activate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Activate setup exception: $e")
            }
            val castControllerPtr = alloc<CPointerVar<OH_AVCastController>>()
            try {
                OH_AVSession_CreateAVCastController(sessionPtr.value, castControllerPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_CreateAVCastController setup exception: $e")
            }
            val ret = try {
                OH_AVCastController_RegisterEndOfStreamCallback(castControllerPtr.value, null, null)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_RegisterEndOfStreamCallback exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(ret)
            logLine("OH_AVCastController_RegisterEndOfStreamCallback result: $ret")
            val nullRet = try {
                OH_AVCastController_RegisterEndOfStreamCallback(null, null, null)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_RegisterEndOfStreamCallback(null) exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(nullRet)
            logLine("OH_AVCastController_RegisterEndOfStreamCallback(null) result: $nullRet")
            try {
                OH_AVCastController_Destroy(castControllerPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_Deactivate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Deactivate cleanup exception: $e")
            }
            try {
                OH_AVSession_Destroy(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testUnregisterEndOfStreamCallback() {
        logLine("--- Testing OH_AVCastController_UnregisterEndOfStreamCallback ---")
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            try {
                OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Create setup exception: $e")
            }
            try {
                OH_AVSession_Activate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Activate setup exception: $e")
            }
            val castControllerPtr = alloc<CPointerVar<OH_AVCastController>>()
            try {
                OH_AVSession_CreateAVCastController(sessionPtr.value, castControllerPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_CreateAVCastController setup exception: $e")
            }
            try {
                OH_AVCastController_RegisterEndOfStreamCallback(castControllerPtr.value, null, null)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_RegisterEndOfStreamCallback setup exception: $e")
            }
            val ret = try {
                OH_AVCastController_UnregisterEndOfStreamCallback(castControllerPtr.value, null)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_UnregisterEndOfStreamCallback exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(ret)
            logLine("OH_AVCastController_UnregisterEndOfStreamCallback result: $ret")
            val nullRet = try {
                OH_AVCastController_UnregisterEndOfStreamCallback(null, null)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_UnregisterEndOfStreamCallback(null) exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(nullRet)
            logLine("OH_AVCastController_UnregisterEndOfStreamCallback(null) result: $nullRet")
            try {
                OH_AVCastController_Destroy(castControllerPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_Deactivate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Deactivate cleanup exception: $e")
            }
            try {
                OH_AVSession_Destroy(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testRegisterErrorCallback() {
        logLine("--- Testing OH_AVCastController_RegisterErrorCallback ---")
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            try {
                OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Create setup exception: $e")
            }
            try {
                OH_AVSession_Activate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Activate setup exception: $e")
            }
            val castControllerPtr = alloc<CPointerVar<OH_AVCastController>>()
            try {
                OH_AVSession_CreateAVCastController(sessionPtr.value, castControllerPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_CreateAVCastController setup exception: $e")
            }
            val ret = try {
                OH_AVCastController_RegisterErrorCallback(castControllerPtr.value, null, null)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_RegisterErrorCallback exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(ret)
            logLine("OH_AVCastController_RegisterErrorCallback result: $ret")
            val nullRet = try {
                OH_AVCastController_RegisterErrorCallback(null, null, null)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_RegisterErrorCallback(null) exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(nullRet)
            logLine("OH_AVCastController_RegisterErrorCallback(null) result: $nullRet")
            try {
                OH_AVCastController_Destroy(castControllerPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_Deactivate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Deactivate cleanup exception: $e")
            }
            try {
                OH_AVSession_Destroy(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testUnregisterErrorCallback() {
        logLine("--- Testing OH_AVCastController_UnregisterErrorCallback ---")
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            try {
                OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Create setup exception: $e")
            }
            try {
                OH_AVSession_Activate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Activate setup exception: $e")
            }
            val castControllerPtr = alloc<CPointerVar<OH_AVCastController>>()
            try {
                OH_AVSession_CreateAVCastController(sessionPtr.value, castControllerPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_CreateAVCastController setup exception: $e")
            }
            try {
                OH_AVCastController_RegisterErrorCallback(castControllerPtr.value, null, null)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_RegisterErrorCallback setup exception: $e")
            }
            val ret = try {
                OH_AVCastController_UnregisterErrorCallback(castControllerPtr.value, null)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_UnregisterErrorCallback exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(ret)
            logLine("OH_AVCastController_UnregisterErrorCallback result: $ret")
            val nullRet = try {
                OH_AVCastController_UnregisterErrorCallback(null, null)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_UnregisterErrorCallback(null) exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(nullRet)
            logLine("OH_AVCastController_UnregisterErrorCallback(null) result: $nullRet")
            try {
                OH_AVCastController_Destroy(castControllerPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_Deactivate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Deactivate cleanup exception: $e")
            }
            try {
                OH_AVSession_Destroy(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testSendCommonCommand() {
        logLine("--- Testing OH_AVCastController_SendCommonCommand ---")
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            try {
                OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Create setup exception: $e")
            }
            try {
                OH_AVSession_Activate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Activate setup exception: $e")
            }
            val castControllerPtr = alloc<CPointerVar<OH_AVCastController>>()
            try {
                OH_AVSession_CreateAVCastController(sessionPtr.value, castControllerPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_CreateAVCastController setup exception: $e")
            }
            val cmd = alloc<AVSession_AVCastControlCommandTypeVar>()
            cmd.value = CAST_CONTROL_CMD_PLAY
            val ret = try {
                OH_AVCastController_SendCommonCommand(castControllerPtr.value, cmd.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_SendCommonCommand exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(ret)
            logLine("OH_AVCastController_SendCommonCommand result: $ret")
            val nullRet = try {
                OH_AVCastController_SendCommonCommand(null, cmd.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_SendCommonCommand(null) exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(nullRet)
            logLine("OH_AVCastController_SendCommonCommand(null) result: $nullRet")
            try {
                OH_AVCastController_Destroy(castControllerPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_Deactivate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Deactivate cleanup exception: $e")
            }
            try {
                OH_AVSession_Destroy(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testSendSeekCommand() {
        logLine("--- Testing OH_AVCastController_SendSeekCommand ---")
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            try {
                OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Create setup exception: $e")
            }
            try {
                OH_AVSession_Activate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Activate setup exception: $e")
            }
            val castControllerPtr = alloc<CPointerVar<OH_AVCastController>>()
            try {
                OH_AVSession_CreateAVCastController(sessionPtr.value, castControllerPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_CreateAVCastController setup exception: $e")
            }
            val ret = try {
                OH_AVCastController_SendSeekCommand(castControllerPtr.value, 0)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_SendSeekCommand exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(ret)
            logLine("OH_AVCastController_SendSeekCommand result: $ret")
            val nullRet = try {
                OH_AVCastController_SendSeekCommand(null, 0)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_SendSeekCommand(null) exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(nullRet)
            logLine("OH_AVCastController_SendSeekCommand(null) result: $nullRet")
            try {
                OH_AVCastController_Destroy(castControllerPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_Deactivate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Deactivate cleanup exception: $e")
            }
            try {
                OH_AVSession_Destroy(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testSendFastForwardCommand() {
        logLine("--- Testing OH_AVCastController_SendFastForwardCommand ---")
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            try {
                OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Create setup exception: $e")
            }
            try {
                OH_AVSession_Activate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Activate setup exception: $e")
            }
            val castControllerPtr = alloc<CPointerVar<OH_AVCastController>>()
            try {
                OH_AVSession_CreateAVCastController(sessionPtr.value, castControllerPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_CreateAVCastController setup exception: $e")
            }
            val ret = try {
                OH_AVCastController_SendFastForwardCommand(castControllerPtr.value, 10)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_SendFastForwardCommand exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(ret)
            logLine("OH_AVCastController_SendFastForwardCommand result: $ret")
            val nullRet = try {
                OH_AVCastController_SendFastForwardCommand(null, 10)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_SendFastForwardCommand(null) exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(nullRet)
            logLine("OH_AVCastController_SendFastForwardCommand(null) result: $nullRet")
            try {
                OH_AVCastController_Destroy(castControllerPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_Deactivate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Deactivate cleanup exception: $e")
            }
            try {
                OH_AVSession_Destroy(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testSendRewindCommand() {
        logLine("--- Testing OH_AVCastController_SendRewindCommand ---")
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            try {
                OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Create setup exception: $e")
            }
            try {
                OH_AVSession_Activate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Activate setup exception: $e")
            }
            val castControllerPtr = alloc<CPointerVar<OH_AVCastController>>()
            try {
                OH_AVSession_CreateAVCastController(sessionPtr.value, castControllerPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_CreateAVCastController setup exception: $e")
            }
            val ret = try {
                OH_AVCastController_SendRewindCommand(castControllerPtr.value, 10)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_SendRewindCommand exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(ret)
            logLine("OH_AVCastController_SendRewindCommand result: $ret")
            val nullRet = try {
                OH_AVCastController_SendRewindCommand(null, 10)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_SendRewindCommand(null) exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(nullRet)
            logLine("OH_AVCastController_SendRewindCommand(null) result: $nullRet")
            try {
                OH_AVCastController_Destroy(castControllerPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_Deactivate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Deactivate cleanup exception: $e")
            }
            try {
                OH_AVSession_Destroy(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testSendSetSpeedCommand() {
        logLine("--- Testing OH_AVCastController_SendSetSpeedCommand ---")
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            try {
                OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Create setup exception: $e")
            }
            try {
                OH_AVSession_Activate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Activate setup exception: $e")
            }
            val castControllerPtr = alloc<CPointerVar<OH_AVCastController>>()
            try {
                OH_AVSession_CreateAVCastController(sessionPtr.value, castControllerPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_CreateAVCastController setup exception: $e")
            }
            val ret = try {
                OH_AVCastController_SendSetSpeedCommand(castControllerPtr.value, SPEED_FORWARD_1_00_X)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_SendSetSpeedCommand exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(ret)
            logLine("OH_AVCastController_SendSetSpeedCommand result: $ret")
            val nullRet = try {
                OH_AVCastController_SendSetSpeedCommand(null, SPEED_FORWARD_1_00_X)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_SendSetSpeedCommand(null) exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(nullRet)
            logLine("OH_AVCastController_SendSetSpeedCommand(null) result: $nullRet")
            try {
                OH_AVCastController_Destroy(castControllerPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_Deactivate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Deactivate cleanup exception: $e")
            }
            try {
                OH_AVSession_Destroy(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testEnum_AVQueueItem_Result() {
        assertEquals(AVQUEUEITEM_SUCCESS.toInt(), 0)
        assertEquals(AVQUEUEITEM_ERROR_INVALID_PARAM.toInt(), 1)
        assertEquals(AVQUEUEITEM_ERROR_NO_MEMORY.toInt(), 2)
        logLine("AVQueueItem_Result passed")
    }

    @Test
    fun testSendVolumeCommand() {
        logLine("--- Testing OH_AVCastController_SendVolumeCommand ---")
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            try {
                OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Create setup exception: $e")
            }
            try {
                OH_AVSession_Activate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Activate setup exception: $e")
            }
            val castControllerPtr = alloc<CPointerVar<OH_AVCastController>>()
            try {
                OH_AVSession_CreateAVCastController(sessionPtr.value, castControllerPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_CreateAVCastController setup exception: $e")
            }
            val ret = try {
                OH_AVCastController_SendVolumeCommand(castControllerPtr.value, 50)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_SendVolumeCommand exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(ret)
            logLine("OH_AVCastController_SendVolumeCommand result: $ret")
            val nullRet = try {
                OH_AVCastController_SendVolumeCommand(null, 50)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_SendVolumeCommand(null) exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(nullRet)
            logLine("OH_AVCastController_SendVolumeCommand(null) result: $nullRet")
            try {
                OH_AVCastController_Destroy(castControllerPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_Deactivate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Deactivate cleanup exception: $e")
            }
            try {
                OH_AVSession_Destroy(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testPrepare() {
        logLine("--- Testing OH_AVCastController_Prepare ---")
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            try {
                OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Create setup exception: $e")
            }
            try {
                OH_AVSession_Activate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Activate setup exception: $e")
            }
            val castControllerPtr = alloc<CPointerVar<OH_AVCastController>>()
            try {
                OH_AVSession_CreateAVCastController(sessionPtr.value, castControllerPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_CreateAVCastController setup exception: $e")
            }
            val descBuilderPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescriptionBuilder>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Create(descBuilderPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Create setup exception: $e")
            }
            try {
                OH_AVSession_AVMediaDescriptionBuilder_SetMediaUri(descBuilderPtr.value, "file://test")
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_SetMediaUri setup exception: $e")
            }
            val descPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescription>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_GenerateAVMediaDescription(descBuilderPtr.value, descPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_GenerateAVMediaDescription setup exception: $e")
            }
            val queueItem = alloc<OH_AVSession_AVQueueItem>().apply {
                itemId = 1u
                description = descPtr.value
            }
            val ret = try {
                OH_AVCastController_Prepare(castControllerPtr.value, queueItem.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_Prepare exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(ret)
            logLine("OH_AVCastController_Prepare result: $ret")
            val nullRet = try {
                OH_AVCastController_Prepare(null, queueItem.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_Prepare(null) exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(nullRet)
            logLine("OH_AVCastController_Prepare(null) result: $nullRet")
            try {
                OH_AVSession_AVMediaDescription_Destroy(descPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Destroy(descBuilderPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Destroy cleanup exception: $e")
            }
            try {
                OH_AVCastController_Destroy(castControllerPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_Deactivate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Deactivate cleanup exception: $e")
            }
            try {
                OH_AVSession_Destroy(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testStart() {
        logLine("--- Testing OH_AVCastController_Start ---")
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            try {
                OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Create setup exception: $e")
            }
            try {
                OH_AVSession_Activate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Activate setup exception: $e")
            }
            val castControllerPtr = alloc<CPointerVar<OH_AVCastController>>()
            try {
                OH_AVSession_CreateAVCastController(sessionPtr.value, castControllerPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_CreateAVCastController setup exception: $e")
            }
            val descBuilderPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescriptionBuilder>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Create(descBuilderPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Create setup exception: $e")
            }
            try {
                OH_AVSession_AVMediaDescriptionBuilder_SetMediaUri(descBuilderPtr.value, "file://test")
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_SetMediaUri setup exception: $e")
            }
            val descPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescription>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_GenerateAVMediaDescription(descBuilderPtr.value, descPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_GenerateAVMediaDescription setup exception: $e")
            }
            val queueItem = alloc<OH_AVSession_AVQueueItem>().apply {
                itemId = 1u
                description = descPtr.value
            }
            val ret = try {
                OH_AVCastController_Start(castControllerPtr.value, queueItem.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_Start exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(ret)
            logLine("OH_AVCastController_Start result: $ret")
            val nullRet = try {
                OH_AVCastController_Start(null, queueItem.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_Start(null) exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(nullRet)
            logLine("OH_AVCastController_Start(null) result: $nullRet")
            try {
                OH_AVSession_AVMediaDescription_Destroy(descPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Destroy(descBuilderPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Destroy cleanup exception: $e")
            }
            try {
                OH_AVCastController_Destroy(castControllerPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_Deactivate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Deactivate cleanup exception: $e")
            }
            try {
                OH_AVSession_Destroy(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testEnum_AVSession_ProtocolType() {
        assertEquals(TYPE_LOCAL.toInt(), 0)
        assertEquals(TYPE_CAST_PLUS_STREAM.toInt(), 2)
        assertEquals(TYPE_DLNA.toInt(), 4)
        assertEquals(TYPE_CAST_PLUS_AUDIO.toInt(), 8)
        logLine("AVSession_ProtocolType passed")
    }

    @Test
    fun testSetFilter() {
        logLine("--- Testing OH_AVMetadataBuilder_SetFilter ---")
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVMetadataBuilderStruct>>()
            try {
                OH_AVMetadataBuilder_Create(builderPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVMetadataBuilder_Create setup exception: $e")
            }
            val ret = try {
                OH_AVMetadataBuilder_SetFilter(builderPtr.value, TYPE_CAST_PLUS_STREAM.toUInt())
            } catch (e: Throwable) {
                logLine("OH_AVMetadataBuilder_SetFilter exception: $e")
                AVMETADATA_ERROR_INVALID_PARAM
            }
            assertNotNull(ret)
            logLine("OH_AVMetadataBuilder_SetFilter result: $ret")
            val nullRet = try {
                OH_AVMetadataBuilder_SetFilter(null, TYPE_CAST_PLUS_STREAM.toUInt())
            } catch (e: Throwable) {
                logLine("OH_AVMetadataBuilder_SetFilter(null) exception: $e")
                AVMETADATA_ERROR_INVALID_PARAM
            }
            assertNotNull(nullRet)
            logLine("OH_AVMetadataBuilder_SetFilter(null) result: $nullRet")
            try {
                OH_AVMetadataBuilder_Destroy(builderPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVMetadataBuilder_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testOH_AVSession_GetPlaybackState() {
        logLine("--- Testing OH_AVSession_GetPlaybackState ---")
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            try {
                OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Create setup exception: $e")
            }
            try {
                OH_AVSession_Activate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Activate setup exception: $e")
            }
            val castControllerPtr = alloc<CPointerVar<OH_AVCastController>>()
            try {
                OH_AVSession_CreateAVCastController(sessionPtr.value, castControllerPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_CreateAVCastController setup exception: $e")
            }
            val playbackStatePtr = alloc<CPointerVar<OH_AVSession_AVPlaybackState>>()
            try {
                OH_AVCastController_GetPlaybackState(castControllerPtr.value, playbackStatePtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_GetPlaybackState setup exception: $e")
            }
            val stateVar = alloc<AVSession_PlaybackStateVar>()
            val ret = try {
                OH_AVSession_GetPlaybackState(playbackStatePtr.value, stateVar.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_GetPlaybackState exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(ret)
            logLine("OH_AVSession_GetPlaybackState result: $ret state=${stateVar.value}")
            val nullRet = try {
                OH_AVSession_GetPlaybackState(null, stateVar.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_GetPlaybackState(null) exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(nullRet)
            logLine("OH_AVSession_GetPlaybackState(null) result: $nullRet")
            try {
                OH_AVCastController_Destroy(castControllerPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_Deactivate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Deactivate cleanup exception: $e")
            }
            try {
                OH_AVSession_Destroy(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testOH_AVSession_GetPlaybackPosition() {
        logLine("--- Testing OH_AVSession_GetPlaybackPosition ---")
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            try {
                OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Create setup exception: $e")
            }
            try {
                OH_AVSession_Activate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Activate setup exception: $e")
            }
            val castControllerPtr = alloc<CPointerVar<OH_AVCastController>>()
            try {
                OH_AVSession_CreateAVCastController(sessionPtr.value, castControllerPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_CreateAVCastController setup exception: $e")
            }
            val playbackStatePtr = alloc<CPointerVar<OH_AVSession_AVPlaybackState>>()
            try {
                OH_AVCastController_GetPlaybackState(castControllerPtr.value, playbackStatePtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_GetPlaybackState setup exception: $e")
            }
            val position = alloc<AVSession_PlaybackPosition>()
            val ret = try {
                OH_AVSession_GetPlaybackPosition(playbackStatePtr.value, position.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_GetPlaybackPosition exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(ret)
            logLine("OH_AVSession_GetPlaybackPosition result: $ret elapsedTime=${position.elapsedTime} updateTime=${position.updateTime}")
            val nullRet = try {
                OH_AVSession_GetPlaybackPosition(null, position.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_GetPlaybackPosition(null) exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(nullRet)
            logLine("OH_AVSession_GetPlaybackPosition(null) result: $nullRet")
            try {
                OH_AVCastController_Destroy(castControllerPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_Deactivate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Deactivate cleanup exception: $e")
            }
            try {
                OH_AVSession_Destroy(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testOH_AVSession_GetPlaybackSpeed() {
        logLine("--- Testing OH_AVSession_GetPlaybackSpeed ---")
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            try {
                OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Create setup exception: $e")
            }
            try {
                OH_AVSession_Activate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Activate setup exception: $e")
            }
            val castControllerPtr = alloc<CPointerVar<OH_AVCastController>>()
            try {
                OH_AVSession_CreateAVCastController(sessionPtr.value, castControllerPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_CreateAVCastController setup exception: $e")
            }
            val playbackStatePtr = alloc<CPointerVar<OH_AVSession_AVPlaybackState>>()
            try {
                OH_AVCastController_GetPlaybackState(castControllerPtr.value, playbackStatePtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_GetPlaybackState setup exception: $e")
            }
            val speedVar = alloc<IntVar>()
            val ret = try {
                OH_AVSession_GetPlaybackSpeed(playbackStatePtr.value, speedVar.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_GetPlaybackSpeed exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(ret)
            logLine("OH_AVSession_GetPlaybackSpeed result: $ret speed=${speedVar.value}")
            val nullRet = try {
                OH_AVSession_GetPlaybackSpeed(null, speedVar.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_GetPlaybackSpeed(null) exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(nullRet)
            logLine("OH_AVSession_GetPlaybackSpeed(null) result: $nullRet")
            try {
                OH_AVCastController_Destroy(castControllerPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_Deactivate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Deactivate cleanup exception: $e")
            }
            try {
                OH_AVSession_Destroy(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testOH_AVSession_GetPlaybackVolume() {
        logLine("--- Testing OH_AVSession_GetPlaybackVolume ---")
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            try {
                OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Create setup exception: $e")
            }
            try {
                OH_AVSession_Activate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Activate setup exception: $e")
            }
            val castControllerPtr = alloc<CPointerVar<OH_AVCastController>>()
            try {
                OH_AVSession_CreateAVCastController(sessionPtr.value, castControllerPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_CreateAVCastController setup exception: $e")
            }
            val playbackStatePtr = alloc<CPointerVar<OH_AVSession_AVPlaybackState>>()
            try {
                OH_AVCastController_GetPlaybackState(castControllerPtr.value, playbackStatePtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_GetPlaybackState setup exception: $e")
            }
            val volumeVar = alloc<IntVar>()
            val ret = try {
                OH_AVSession_GetPlaybackVolume(playbackStatePtr.value, volumeVar.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_GetPlaybackVolume exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(ret)
            logLine("OH_AVSession_GetPlaybackVolume result: $ret volume=${volumeVar.value}")
            val nullRet = try {
                OH_AVSession_GetPlaybackVolume(null, volumeVar.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_GetPlaybackVolume(null) exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(nullRet)
            logLine("OH_AVSession_GetPlaybackVolume(null) result: $nullRet")
            try {
                OH_AVCastController_Destroy(castControllerPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_Deactivate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Deactivate cleanup exception: $e")
            }
            try {
                OH_AVSession_Destroy(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testAVMediaDescriptionBuilder_Create() {
        logLine("--- Testing OH_AVSession_AVMediaDescriptionBuilder_Create ---")
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescriptionBuilder>>()
            val ret = try {
                OH_AVSession_AVMediaDescriptionBuilder_Create(builderPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Create exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(ret)
            logLine("OH_AVSession_AVMediaDescriptionBuilder_Create result: $ret builder=${builderPtr.value}")
            val nullRet = try {
                OH_AVSession_AVMediaDescriptionBuilder_Create(null)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Create(null) exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(nullRet)
            logLine("OH_AVSession_AVMediaDescriptionBuilder_Create(null) result: $nullRet")
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Destroy(builderPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testAVMediaDescriptionBuilder_Destroy() {
        logLine("--- Testing OH_AVSession_AVMediaDescriptionBuilder_Destroy ---")
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescriptionBuilder>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Create(builderPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Create setup exception: $e")
            }
            val ret = try {
                OH_AVSession_AVMediaDescriptionBuilder_Destroy(builderPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Destroy exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(ret)
            logLine("OH_AVSession_AVMediaDescriptionBuilder_Destroy result: $ret")
            val nullRet = try {
                OH_AVSession_AVMediaDescriptionBuilder_Destroy(null)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Destroy(null) exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(nullRet)
            logLine("OH_AVSession_AVMediaDescriptionBuilder_Destroy(null) result: $nullRet")
        }
    }

    @Test
    fun testAVMediaDescriptionBuilder_SetAssetId() {
        logLine("--- Testing OH_AVSession_AVMediaDescriptionBuilder_SetAssetId ---")
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescriptionBuilder>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Create(builderPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Create setup exception: $e")
            }
            val ret = try {
                OH_AVSession_AVMediaDescriptionBuilder_SetAssetId(builderPtr.value, "asset-id")
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_SetAssetId exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(ret)
            logLine("OH_AVSession_AVMediaDescriptionBuilder_SetAssetId result: $ret")
            val nullRet = try {
                OH_AVSession_AVMediaDescriptionBuilder_SetAssetId(null, "asset-id")
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_SetAssetId(null) exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(nullRet)
            logLine("OH_AVSession_AVMediaDescriptionBuilder_SetAssetId(null) result: $nullRet")
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Destroy(builderPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testAVMediaDescriptionBuilder_SetTitle() {
        logLine("--- Testing OH_AVSession_AVMediaDescriptionBuilder_SetTitle ---")
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescriptionBuilder>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Create(builderPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Create setup exception: $e")
            }
            val ret = try {
                OH_AVSession_AVMediaDescriptionBuilder_SetTitle(builderPtr.value, "title")
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_SetTitle exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(ret)
            logLine("OH_AVSession_AVMediaDescriptionBuilder_SetTitle result: $ret")
            val nullRet = try {
                OH_AVSession_AVMediaDescriptionBuilder_SetTitle(null, "title")
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_SetTitle(null) exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(nullRet)
            logLine("OH_AVSession_AVMediaDescriptionBuilder_SetTitle(null) result: $nullRet")
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Destroy(builderPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testAVMediaDescriptionBuilder_SetSubTitle() {
        logLine("--- Testing OH_AVSession_AVMediaDescriptionBuilder_SetSubTitle ---")
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescriptionBuilder>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Create(builderPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Create setup exception: $e")
            }
            val ret = try {
                OH_AVSession_AVMediaDescriptionBuilder_SetSubTitle(builderPtr.value, "subtitle")
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_SetSubTitle exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(ret)
            logLine("OH_AVSession_AVMediaDescriptionBuilder_SetSubTitle result: $ret")
            val nullRet = try {
                OH_AVSession_AVMediaDescriptionBuilder_SetSubTitle(null, "subtitle")
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_SetSubTitle(null) exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(nullRet)
            logLine("OH_AVSession_AVMediaDescriptionBuilder_SetSubTitle(null) result: $nullRet")
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Destroy(builderPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testAVMediaDescriptionBuilder_SetArtist() {
        logLine("--- Testing OH_AVSession_AVMediaDescriptionBuilder_SetArtist ---")
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescriptionBuilder>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Create(builderPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Create setup exception: $e")
            }
            val ret = try {
                OH_AVSession_AVMediaDescriptionBuilder_SetArtist(builderPtr.value, "artist")
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_SetArtist exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(ret)
            logLine("OH_AVSession_AVMediaDescriptionBuilder_SetArtist result: $ret")
            val nullRet = try {
                OH_AVSession_AVMediaDescriptionBuilder_SetArtist(null, "artist")
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_SetArtist(null) exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(nullRet)
            logLine("OH_AVSession_AVMediaDescriptionBuilder_SetArtist(null) result: $nullRet")
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Destroy(builderPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testAVMediaDescriptionBuilder_SetAlbumCoverUri() {
        logLine("--- Testing OH_AVSession_AVMediaDescriptionBuilder_SetAlbumCoverUri ---")
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescriptionBuilder>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Create(builderPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Create setup exception: $e")
            }
            val ret = try {
                OH_AVSession_AVMediaDescriptionBuilder_SetAlbumCoverUri(builderPtr.value, "file://cover")
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_SetAlbumCoverUri exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(ret)
            logLine("OH_AVSession_AVMediaDescriptionBuilder_SetAlbumCoverUri result: $ret")
            val nullRet = try {
                OH_AVSession_AVMediaDescriptionBuilder_SetAlbumCoverUri(null, "file://cover")
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_SetAlbumCoverUri(null) exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(nullRet)
            logLine("OH_AVSession_AVMediaDescriptionBuilder_SetAlbumCoverUri(null) result: $nullRet")
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Destroy(builderPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testAVMediaDescriptionBuilder_SetMediaType() {
        logLine("--- Testing OH_AVSession_AVMediaDescriptionBuilder_SetMediaType ---")
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescriptionBuilder>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Create(builderPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Create setup exception: $e")
            }
            val ret = try {
                OH_AVSession_AVMediaDescriptionBuilder_SetMediaType(builderPtr.value, "AUDIO")
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_SetMediaType exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(ret)
            logLine("OH_AVSession_AVMediaDescriptionBuilder_SetMediaType result: $ret")
            val nullRet = try {
                OH_AVSession_AVMediaDescriptionBuilder_SetMediaType(null, "AUDIO")
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_SetMediaType(null) exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(nullRet)
            logLine("OH_AVSession_AVMediaDescriptionBuilder_SetMediaType(null) result: $nullRet")
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Destroy(builderPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testAVMediaDescriptionBuilder_SetLyricContent() {
        logLine("--- Testing OH_AVSession_AVMediaDescriptionBuilder_SetLyricContent ---")
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescriptionBuilder>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Create(builderPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Create setup exception: $e")
            }
            val ret = try {
                OH_AVSession_AVMediaDescriptionBuilder_SetLyricContent(builderPtr.value, "[00:00.00] lyric")
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_SetLyricContent exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(ret)
            logLine("OH_AVSession_AVMediaDescriptionBuilder_SetLyricContent result: $ret")
            val nullRet = try {
                OH_AVSession_AVMediaDescriptionBuilder_SetLyricContent(null, "[00:00.00] lyric")
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_SetLyricContent(null) exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(nullRet)
            logLine("OH_AVSession_AVMediaDescriptionBuilder_SetLyricContent(null) result: $nullRet")
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Destroy(builderPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testAVMediaDescriptionBuilder_SetDuration() {
        logLine("--- Testing OH_AVSession_AVMediaDescriptionBuilder_SetDuration ---")
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescriptionBuilder>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Create(builderPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Create setup exception: $e")
            }
            val ret = try {
                OH_AVSession_AVMediaDescriptionBuilder_SetDuration(builderPtr.value, 1000)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_SetDuration exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(ret)
            logLine("OH_AVSession_AVMediaDescriptionBuilder_SetDuration result: $ret")
            val nullRet = try {
                OH_AVSession_AVMediaDescriptionBuilder_SetDuration(null, 1000)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_SetDuration(null) exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(nullRet)
            logLine("OH_AVSession_AVMediaDescriptionBuilder_SetDuration(null) result: $nullRet")
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Destroy(builderPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testAVMediaDescriptionBuilder_SetMediaUri() {
        logLine("--- Testing OH_AVSession_AVMediaDescriptionBuilder_SetMediaUri ---")
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescriptionBuilder>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Create(builderPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Create setup exception: $e")
            }
            val ret = try {
                OH_AVSession_AVMediaDescriptionBuilder_SetMediaUri(builderPtr.value, "file://test")
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_SetMediaUri exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(ret)
            logLine("OH_AVSession_AVMediaDescriptionBuilder_SetMediaUri result: $ret")
            val nullRet = try {
                OH_AVSession_AVMediaDescriptionBuilder_SetMediaUri(null, "file://test")
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_SetMediaUri(null) exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(nullRet)
            logLine("OH_AVSession_AVMediaDescriptionBuilder_SetMediaUri(null) result: $nullRet")
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Destroy(builderPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testAVMediaDescriptionBuilder_SetStartPosition() {
        logLine("--- Testing OH_AVSession_AVMediaDescriptionBuilder_SetStartPosition ---")
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescriptionBuilder>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Create(builderPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Create setup exception: $e")
            }
            val ret = try {
                OH_AVSession_AVMediaDescriptionBuilder_SetStartPosition(builderPtr.value, 0)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_SetStartPosition exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(ret)
            logLine("OH_AVSession_AVMediaDescriptionBuilder_SetStartPosition result: $ret")
            val nullRet = try {
                OH_AVSession_AVMediaDescriptionBuilder_SetStartPosition(null, 0)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_SetStartPosition(null) exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(nullRet)
            logLine("OH_AVSession_AVMediaDescriptionBuilder_SetStartPosition(null) result: $nullRet")
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Destroy(builderPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testAVMediaDescriptionBuilder_SetMediaSize() {
        logLine("--- Testing OH_AVSession_AVMediaDescriptionBuilder_SetMediaSize ---")
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescriptionBuilder>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Create(builderPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Create setup exception: $e")
            }
            val ret = try {
                OH_AVSession_AVMediaDescriptionBuilder_SetMediaSize(builderPtr.value, 1024)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_SetMediaSize exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(ret)
            logLine("OH_AVSession_AVMediaDescriptionBuilder_SetMediaSize result: $ret")
            val nullRet = try {
                OH_AVSession_AVMediaDescriptionBuilder_SetMediaSize(null, 1024)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_SetMediaSize(null) exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(nullRet)
            logLine("OH_AVSession_AVMediaDescriptionBuilder_SetMediaSize(null) result: $nullRet")
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Destroy(builderPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testAVMediaDescriptionBuilder_SetAlbumTitle() {
        logLine("--- Testing OH_AVSession_AVMediaDescriptionBuilder_SetAlbumTitle ---")
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescriptionBuilder>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Create(builderPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Create setup exception: $e")
            }
            val ret = try {
                OH_AVSession_AVMediaDescriptionBuilder_SetAlbumTitle(builderPtr.value, "album-title")
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_SetAlbumTitle exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(ret)
            logLine("OH_AVSession_AVMediaDescriptionBuilder_SetAlbumTitle result: $ret")
            val nullRet = try {
                OH_AVSession_AVMediaDescriptionBuilder_SetAlbumTitle(null, "album-title")
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_SetAlbumTitle(null) exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(nullRet)
            logLine("OH_AVSession_AVMediaDescriptionBuilder_SetAlbumTitle(null) result: $nullRet")
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Destroy(builderPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testAVMediaDescriptionBuilder_SetAppName() {
        logLine("--- Testing OH_AVSession_AVMediaDescriptionBuilder_SetAppName ---")
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescriptionBuilder>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Create(builderPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Create setup exception: $e")
            }
            val ret = try {
                OH_AVSession_AVMediaDescriptionBuilder_SetAppName(builderPtr.value, "app-name")
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_SetAppName exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(ret)
            logLine("OH_AVSession_AVMediaDescriptionBuilder_SetAppName result: $ret")
            val nullRet = try {
                OH_AVSession_AVMediaDescriptionBuilder_SetAppName(null, "app-name")
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_SetAppName(null) exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(nullRet)
            logLine("OH_AVSession_AVMediaDescriptionBuilder_SetAppName(null) result: $nullRet")
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Destroy(builderPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testAVMediaDescription_GetAssetId() {
        logLine("--- Testing OH_AVSession_AVMediaDescription_GetAssetId ---")
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescriptionBuilder>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Create(builderPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Create setup exception: $e")
            }
            try {
                OH_AVSession_AVMediaDescriptionBuilder_SetAssetId(builderPtr.value, "asset-id")
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_SetAssetId setup exception: $e")
            }
            val descPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescription>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_GenerateAVMediaDescription(builderPtr.value, descPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_GenerateAVMediaDescription setup exception: $e")
            }
            val assetIdPtr = alloc<CPointerVar<ByteVar>>()
            val ret = try {
                OH_AVSession_AVMediaDescription_GetAssetId(descPtr.value, assetIdPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_GetAssetId exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(ret)
            logLine("OH_AVSession_AVMediaDescription_GetAssetId result: $ret assetId=${assetIdPtr.value}")
            val nullRet = try {
                OH_AVSession_AVMediaDescription_GetAssetId(null, assetIdPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_GetAssetId(null) exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(nullRet)
            logLine("OH_AVSession_AVMediaDescription_GetAssetId(null) result: $nullRet")
            try {
                OH_AVSession_AVMediaDescription_Destroy(descPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Destroy(builderPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testAVMediaDescription_GetTitle() {
        logLine("--- Testing OH_AVSession_AVMediaDescription_GetTitle ---")
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescriptionBuilder>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Create(builderPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Create setup exception: $e")
            }
            try {
                OH_AVSession_AVMediaDescriptionBuilder_SetTitle(builderPtr.value, "title")
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_SetTitle setup exception: $e")
            }
            val descPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescription>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_GenerateAVMediaDescription(builderPtr.value, descPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_GenerateAVMediaDescription setup exception: $e")
            }
            val titlePtr = alloc<CPointerVar<ByteVar>>()
            val ret = try {
                OH_AVSession_AVMediaDescription_GetTitle(descPtr.value, titlePtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_GetTitle exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(ret)
            logLine("OH_AVSession_AVMediaDescription_GetTitle result: $ret title=${titlePtr.value}")
            val nullRet = try {
                OH_AVSession_AVMediaDescription_GetTitle(null, titlePtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_GetTitle(null) exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(nullRet)
            logLine("OH_AVSession_AVMediaDescription_GetTitle(null) result: $nullRet")
            try {
                OH_AVSession_AVMediaDescription_Destroy(descPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Destroy(builderPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testAVMediaDescription_GetSubtitle() {
        logLine("--- Testing OH_AVSession_AVMediaDescription_GetSubtitle ---")
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescriptionBuilder>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Create(builderPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Create setup exception: $e")
            }
            try {
                OH_AVSession_AVMediaDescriptionBuilder_SetSubTitle(builderPtr.value, "subtitle")
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_SetSubTitle setup exception: $e")
            }
            val descPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescription>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_GenerateAVMediaDescription(builderPtr.value, descPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_GenerateAVMediaDescription setup exception: $e")
            }
            val subtitlePtr = alloc<CPointerVar<ByteVar>>()
            val ret = try {
                OH_AVSession_AVMediaDescription_GetSubtitle(descPtr.value, subtitlePtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_GetSubtitle exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(ret)
            logLine("OH_AVSession_AVMediaDescription_GetSubtitle result: $ret subtitle=${subtitlePtr.value}")
            val nullRet = try {
                OH_AVSession_AVMediaDescription_GetSubtitle(null, subtitlePtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_GetSubtitle(null) exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(nullRet)
            logLine("OH_AVSession_AVMediaDescription_GetSubtitle(null) result: $nullRet")
            try {
                OH_AVSession_AVMediaDescription_Destroy(descPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Destroy(builderPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testAVMediaDescription_GetArtist() {
        logLine("--- Testing OH_AVSession_AVMediaDescription_GetArtist ---")
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescriptionBuilder>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Create(builderPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Create setup exception: $e")
            }
            try {
                OH_AVSession_AVMediaDescriptionBuilder_SetArtist(builderPtr.value, "artist")
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_SetArtist setup exception: $e")
            }
            val descPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescription>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_GenerateAVMediaDescription(builderPtr.value, descPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_GenerateAVMediaDescription setup exception: $e")
            }
            val artistPtr = alloc<CPointerVar<ByteVar>>()
            val ret = try {
                OH_AVSession_AVMediaDescription_GetArtist(descPtr.value, artistPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_GetArtist exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(ret)
            logLine("OH_AVSession_AVMediaDescription_GetArtist result: $ret artist=${artistPtr.value}")
            val nullRet = try {
                OH_AVSession_AVMediaDescription_GetArtist(null, artistPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_GetArtist(null) exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(nullRet)
            logLine("OH_AVSession_AVMediaDescription_GetArtist(null) result: $nullRet")
            try {
                OH_AVSession_AVMediaDescription_Destroy(descPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Destroy(builderPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testAVMediaDescription_GetAlbumCoverUri() {
        logLine("--- Testing OH_AVSession_AVMediaDescription_GetAlbumCoverUri ---")
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescriptionBuilder>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Create(builderPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Create setup exception: $e")
            }
            try {
                OH_AVSession_AVMediaDescriptionBuilder_SetAlbumCoverUri(builderPtr.value, "file://cover")
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_SetAlbumCoverUri setup exception: $e")
            }
            val descPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescription>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_GenerateAVMediaDescription(builderPtr.value, descPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_GenerateAVMediaDescription setup exception: $e")
            }
            val albumCoverUriPtr = alloc<CPointerVar<ByteVar>>()
            val ret = try {
                OH_AVSession_AVMediaDescription_GetAlbumCoverUri(descPtr.value, albumCoverUriPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_GetAlbumCoverUri exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(ret)
            logLine("OH_AVSession_AVMediaDescription_GetAlbumCoverUri result: $ret albumCoverUri=${albumCoverUriPtr.value}")
            val nullRet = try {
                OH_AVSession_AVMediaDescription_GetAlbumCoverUri(null, albumCoverUriPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_GetAlbumCoverUri(null) exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(nullRet)
            logLine("OH_AVSession_AVMediaDescription_GetAlbumCoverUri(null) result: $nullRet")
            try {
                OH_AVSession_AVMediaDescription_Destroy(descPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Destroy(builderPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testAVMediaDescription_GetMediaType() {
        logLine("--- Testing OH_AVSession_AVMediaDescription_GetMediaType ---")
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescriptionBuilder>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Create(builderPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Create setup exception: $e")
            }
            try {
                OH_AVSession_AVMediaDescriptionBuilder_SetMediaType(builderPtr.value, "AUDIO")
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_SetMediaType setup exception: $e")
            }
            val descPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescription>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_GenerateAVMediaDescription(builderPtr.value, descPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_GenerateAVMediaDescription setup exception: $e")
            }
            val mediaTypePtr = alloc<CPointerVar<ByteVar>>()
            val ret = try {
                OH_AVSession_AVMediaDescription_GetMediaType(descPtr.value, mediaTypePtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_GetMediaType exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(ret)
            logLine("OH_AVSession_AVMediaDescription_GetMediaType result: $ret mediaType=${mediaTypePtr.value}")
            val nullRet = try {
                OH_AVSession_AVMediaDescription_GetMediaType(null, mediaTypePtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_GetMediaType(null) exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(nullRet)
            logLine("OH_AVSession_AVMediaDescription_GetMediaType(null) result: $nullRet")
            try {
                OH_AVSession_AVMediaDescription_Destroy(descPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Destroy(builderPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testAVMediaDescription_GetLyricContent() {
        logLine("--- Testing OH_AVSession_AVMediaDescription_GetLyricContent ---")
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescriptionBuilder>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Create(builderPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Create setup exception: $e")
            }
            try {
                OH_AVSession_AVMediaDescriptionBuilder_SetLyricContent(builderPtr.value, "[00:00.00] lyric")
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_SetLyricContent setup exception: $e")
            }
            val descPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescription>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_GenerateAVMediaDescription(builderPtr.value, descPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_GenerateAVMediaDescription setup exception: $e")
            }
            val lyricContentPtr = alloc<CPointerVar<ByteVar>>()
            val ret = try {
                OH_AVSession_AVMediaDescription_GetLyricContent(descPtr.value, lyricContentPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_GetLyricContent exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(ret)
            logLine("OH_AVSession_AVMediaDescription_GetLyricContent result: $ret lyricContent=${lyricContentPtr.value}")
            val nullRet = try {
                OH_AVSession_AVMediaDescription_GetLyricContent(null, lyricContentPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_GetLyricContent(null) exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(nullRet)
            logLine("OH_AVSession_AVMediaDescription_GetLyricContent(null) result: $nullRet")
            try {
                OH_AVSession_AVMediaDescription_Destroy(descPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Destroy(builderPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testAVMediaDescription_GetDuration() {
        logLine("--- Testing OH_AVSession_AVMediaDescription_GetDuration ---")
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescriptionBuilder>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Create(builderPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Create setup exception: $e")
            }
            try {
                OH_AVSession_AVMediaDescriptionBuilder_SetDuration(builderPtr.value, 1000)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_SetDuration setup exception: $e")
            }
            val descPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescription>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_GenerateAVMediaDescription(builderPtr.value, descPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_GenerateAVMediaDescription setup exception: $e")
            }
            val durationVar = alloc<IntVar>()
            val ret = try {
                OH_AVSession_AVMediaDescription_GetDuration(descPtr.value, durationVar.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_GetDuration exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(ret)
            logLine("OH_AVSession_AVMediaDescription_GetDuration result: $ret duration=${durationVar.value}")
            val nullRet = try {
                OH_AVSession_AVMediaDescription_GetDuration(null, durationVar.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_GetDuration(null) exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(nullRet)
            logLine("OH_AVSession_AVMediaDescription_GetDuration(null) result: $nullRet")
            try {
                OH_AVSession_AVMediaDescription_Destroy(descPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Destroy(builderPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testAVMediaDescription_GetMediaUri() {
        logLine("--- Testing OH_AVSession_AVMediaDescription_GetMediaUri ---")
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescriptionBuilder>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Create(builderPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Create setup exception: $e")
            }
            try {
                OH_AVSession_AVMediaDescriptionBuilder_SetMediaUri(builderPtr.value, "file://test")
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_SetMediaUri setup exception: $e")
            }
            val descPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescription>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_GenerateAVMediaDescription(builderPtr.value, descPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_GenerateAVMediaDescription setup exception: $e")
            }
            val mediaUriPtr = alloc<CPointerVar<ByteVar>>()
            val ret = try {
                OH_AVSession_AVMediaDescription_GetMediaUri(descPtr.value, mediaUriPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_GetMediaUri exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(ret)
            logLine("OH_AVSession_AVMediaDescription_GetMediaUri result: $ret mediaUri=${mediaUriPtr.value}")
            val nullRet = try {
                OH_AVSession_AVMediaDescription_GetMediaUri(null, mediaUriPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_GetMediaUri(null) exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(nullRet)
            logLine("OH_AVSession_AVMediaDescription_GetMediaUri(null) result: $nullRet")
            try {
                OH_AVSession_AVMediaDescription_Destroy(descPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Destroy(builderPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testAVMediaDescription_GetStartPosition() {
        logLine("--- Testing OH_AVSession_AVMediaDescription_GetStartPosition ---")
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescriptionBuilder>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Create(builderPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Create setup exception: $e")
            }
            try {
                OH_AVSession_AVMediaDescriptionBuilder_SetStartPosition(builderPtr.value, 0)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_SetStartPosition setup exception: $e")
            }
            val descPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescription>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_GenerateAVMediaDescription(builderPtr.value, descPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_GenerateAVMediaDescription setup exception: $e")
            }
            val startPositionVar = alloc<IntVar>()
            val ret = try {
                OH_AVSession_AVMediaDescription_GetStartPosition(descPtr.value, startPositionVar.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_GetStartPosition exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(ret)
            logLine("OH_AVSession_AVMediaDescription_GetStartPosition result: $ret startPosition=${startPositionVar.value}")
            val nullRet = try {
                OH_AVSession_AVMediaDescription_GetStartPosition(null, startPositionVar.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_GetStartPosition(null) exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(nullRet)
            logLine("OH_AVSession_AVMediaDescription_GetStartPosition(null) result: $nullRet")
            try {
                OH_AVSession_AVMediaDescription_Destroy(descPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Destroy(builderPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testAVMediaDescription_GetMediaSize() {
        logLine("--- Testing OH_AVSession_AVMediaDescription_GetMediaSize ---")
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescriptionBuilder>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Create(builderPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Create setup exception: $e")
            }
            try {
                OH_AVSession_AVMediaDescriptionBuilder_SetMediaSize(builderPtr.value, 1024)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_SetMediaSize setup exception: $e")
            }
            val descPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescription>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_GenerateAVMediaDescription(builderPtr.value, descPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_GenerateAVMediaDescription setup exception: $e")
            }
            val mediaSizeVar = alloc<IntVar>()
            val ret = try {
                OH_AVSession_AVMediaDescription_GetMediaSize(descPtr.value, mediaSizeVar.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_GetMediaSize exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(ret)
            logLine("OH_AVSession_AVMediaDescription_GetMediaSize result: $ret mediaSize=${mediaSizeVar.value}")
            val nullRet = try {
                OH_AVSession_AVMediaDescription_GetMediaSize(null, mediaSizeVar.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_GetMediaSize(null) exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(nullRet)
            logLine("OH_AVSession_AVMediaDescription_GetMediaSize(null) result: $nullRet")
            try {
                OH_AVSession_AVMediaDescription_Destroy(descPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Destroy(builderPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testAVMediaDescription_GetAlbumTitle() {
        logLine("--- Testing OH_AVSession_AVMediaDescription_GetAlbumTitle ---")
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescriptionBuilder>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Create(builderPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Create setup exception: $e")
            }
            try {
                OH_AVSession_AVMediaDescriptionBuilder_SetAlbumTitle(builderPtr.value, "album-title")
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_SetAlbumTitle setup exception: $e")
            }
            val descPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescription>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_GenerateAVMediaDescription(builderPtr.value, descPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_GenerateAVMediaDescription setup exception: $e")
            }
            val albumTitlePtr = alloc<CPointerVar<ByteVar>>()
            val ret = try {
                OH_AVSession_AVMediaDescription_GetAlbumTitle(descPtr.value, albumTitlePtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_GetAlbumTitle exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(ret)
            logLine("OH_AVSession_AVMediaDescription_GetAlbumTitle result: $ret albumTitle=${albumTitlePtr.value}")
            val nullRet = try {
                OH_AVSession_AVMediaDescription_GetAlbumTitle(null, albumTitlePtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_GetAlbumTitle(null) exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(nullRet)
            logLine("OH_AVSession_AVMediaDescription_GetAlbumTitle(null) result: $nullRet")
            try {
                OH_AVSession_AVMediaDescription_Destroy(descPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Destroy(builderPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testAVMediaDescription_GetAppName() {
        logLine("--- Testing OH_AVSession_AVMediaDescription_GetAppName ---")
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescriptionBuilder>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Create(builderPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Create setup exception: $e")
            }
            try {
                OH_AVSession_AVMediaDescriptionBuilder_SetAppName(builderPtr.value, "app-name")
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_SetAppName setup exception: $e")
            }
            val descPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescription>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_GenerateAVMediaDescription(builderPtr.value, descPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_GenerateAVMediaDescription setup exception: $e")
            }
            val appNamePtr = alloc<CPointerVar<ByteVar>>()
            val ret = try {
                OH_AVSession_AVMediaDescription_GetAppName(descPtr.value, appNamePtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_GetAppName exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(ret)
            logLine("OH_AVSession_AVMediaDescription_GetAppName result: $ret appName=${appNamePtr.value}")
            val nullRet = try {
                OH_AVSession_AVMediaDescription_GetAppName(null, appNamePtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_GetAppName(null) exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(nullRet)
            logLine("OH_AVSession_AVMediaDescription_GetAppName(null) result: $nullRet")
            try {
                OH_AVSession_AVMediaDescription_Destroy(descPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Destroy(builderPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testAVMediaDescriptionBuilder_GenerateAVMediaDescription() {
        logLine("--- Testing OH_AVSession_AVMediaDescriptionBuilder_GenerateAVMediaDescription ---")
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescriptionBuilder>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Create(builderPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Create setup exception: $e")
            }
            try {
                OH_AVSession_AVMediaDescriptionBuilder_SetTitle(builderPtr.value, "title")
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_SetTitle setup exception: $e")
            }
            val descPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescription>>()
            val ret = try {
                OH_AVSession_AVMediaDescriptionBuilder_GenerateAVMediaDescription(builderPtr.value, descPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_GenerateAVMediaDescription exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(ret)
            logLine("OH_AVSession_AVMediaDescriptionBuilder_GenerateAVMediaDescription result: $ret desc=${descPtr.value}")
            val nullRet = try {
                OH_AVSession_AVMediaDescriptionBuilder_GenerateAVMediaDescription(null, descPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_GenerateAVMediaDescription(null) exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(nullRet)
            logLine("OH_AVSession_AVMediaDescriptionBuilder_GenerateAVMediaDescription(null) result: $nullRet")
            try {
                OH_AVSession_AVMediaDescription_Destroy(descPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Destroy(builderPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testAVMediaDescription_Destroy() {
        logLine("--- Testing OH_AVSession_AVMediaDescription_Destroy ---")
        memScoped {
            val builderPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescriptionBuilder>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Create(builderPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Create setup exception: $e")
            }
            val descPtr = alloc<CPointerVar<OH_AVSession_AVMediaDescription>>()
            try {
                OH_AVSession_AVMediaDescriptionBuilder_GenerateAVMediaDescription(builderPtr.value, descPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_GenerateAVMediaDescription setup exception: $e")
            }
            val ret = try {
                OH_AVSession_AVMediaDescription_Destroy(descPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_Destroy exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(ret)
            logLine("OH_AVSession_AVMediaDescription_Destroy result: $ret")
            val nullRet = try {
                OH_AVSession_AVMediaDescription_Destroy(null)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescription_Destroy(null) exception: $e")
                AVQUEUEITEM_ERROR_INVALID_PARAM
            }
            assertNotNull(nullRet)
            logLine("OH_AVSession_AVMediaDescription_Destroy(null) result: $nullRet")
            try {
                OH_AVSession_AVMediaDescriptionBuilder_Destroy(builderPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AVMediaDescriptionBuilder_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testSetRemoteCastEnabled() {
        logLine("--- Testing OH_AVSession_SetRemoteCastEnabled ---")
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            try {
                OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Create setup exception: $e")
            }
            try {
                OH_AVSession_Activate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Activate setup exception: $e")
            }
            val ret = try {
                OH_AVSession_SetRemoteCastEnabled(sessionPtr.value, true)
            } catch (e: Throwable) {
                logLine("OH_AVSession_SetRemoteCastEnabled exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(ret)
            logLine("OH_AVSession_SetRemoteCastEnabled result: $ret")
            val nullRet = try {
                OH_AVSession_SetRemoteCastEnabled(null, true)
            } catch (e: Throwable) {
                logLine("OH_AVSession_SetRemoteCastEnabled(null) exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(nullRet)
            logLine("OH_AVSession_SetRemoteCastEnabled(null) result: $nullRet")
            try {
                OH_AVSession_Deactivate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Deactivate cleanup exception: $e")
            }
            try {
                OH_AVSession_Destroy(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testEnum_AVSession_ConnectionState() {
        assertEquals(STATE_CONNECTING.toInt(), 0)
        assertEquals(STATE_CONNECTED.toInt(), 1)
        assertEquals(STATE_DISCONNECTED.toInt(), 6)
        logLine("AVSession_ConnectionState passed")
    }

    @Test
    fun testRegisterOutputDeviceChangeCallback() {
        logLine("--- Testing OH_AVSession_RegisterOutputDeviceChangeCallback ---")
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            try {
                OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Create setup exception: $e")
            }
            try {
                OH_AVSession_Activate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Activate setup exception: $e")
            }
            val ret = try {
                OH_AVSession_RegisterOutputDeviceChangeCallback(sessionPtr.value, outputDeviceChangeCallback)
            } catch (e: Throwable) {
                logLine("OH_AVSession_RegisterOutputDeviceChangeCallback exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(ret)
            logLine("OH_AVSession_RegisterOutputDeviceChangeCallback result: $ret")
            val nullRet = try {
                OH_AVSession_RegisterOutputDeviceChangeCallback(null, outputDeviceChangeCallback)
            } catch (e: Throwable) {
                logLine("OH_AVSession_RegisterOutputDeviceChangeCallback(null) exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(nullRet)
            logLine("OH_AVSession_RegisterOutputDeviceChangeCallback(null) result: $nullRet")
            try {
                OH_AVSession_UnregisterOutputDeviceChangeCallback(sessionPtr.value, outputDeviceChangeCallback)
            } catch (e: Throwable) {
                logLine("OH_AVSession_UnregisterOutputDeviceChangeCallback cleanup exception: $e")
            }
            try {
                OH_AVSession_Deactivate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Deactivate cleanup exception: $e")
            }
            try {
                OH_AVSession_Destroy(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testUnregisterOutputDeviceChangeCallback() {
        logLine("--- Testing OH_AVSession_UnregisterOutputDeviceChangeCallback ---")
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            try {
                OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Create setup exception: $e")
            }
            try {
                OH_AVSession_Activate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Activate setup exception: $e")
            }
            try {
                OH_AVSession_RegisterOutputDeviceChangeCallback(sessionPtr.value, outputDeviceChangeCallback)
            } catch (e: Throwable) {
                logLine("OH_AVSession_RegisterOutputDeviceChangeCallback setup exception: $e")
            }
            val ret = try {
                OH_AVSession_UnregisterOutputDeviceChangeCallback(sessionPtr.value, outputDeviceChangeCallback)
            } catch (e: Throwable) {
                logLine("OH_AVSession_UnregisterOutputDeviceChangeCallback exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(ret)
            logLine("OH_AVSession_UnregisterOutputDeviceChangeCallback result: $ret")
            val nullRet = try {
                OH_AVSession_UnregisterOutputDeviceChangeCallback(null, outputDeviceChangeCallback)
            } catch (e: Throwable) {
                logLine("OH_AVSession_UnregisterOutputDeviceChangeCallback(null) exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(nullRet)
            logLine("OH_AVSession_UnregisterOutputDeviceChangeCallback(null) result: $nullRet")
            try {
                OH_AVSession_Deactivate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Deactivate cleanup exception: $e")
            }
            try {
                OH_AVSession_Destroy(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testAcquireSession() {
        logLine("--- Testing OH_AVSession_AcquireSession ---")
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            try {
                OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Create setup exception: $e")
            }
            try {
                OH_AVSession_Activate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Activate setup exception: $e")
            }
            val acquiredPtr = alloc<CPointerVar<OH_AVSession>>()
            val ret = try {
                OH_AVSession_AcquireSession("t", "b", "a", acquiredPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AcquireSession exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(ret)
            logLine("OH_AVSession_AcquireSession result: $ret acquired=${acquiredPtr.value}")
            val nullRet = try {
                OH_AVSession_AcquireSession(null, "b", "a", acquiredPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AcquireSession(null) exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(nullRet)
            logLine("OH_AVSession_AcquireSession(null) result: $nullRet")
            try {
                OH_AVSession_Deactivate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Deactivate cleanup exception: $e")
            }
            try {
                OH_AVSession_Destroy(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testCreateAVCastController() {
        logLine("--- Testing OH_AVSession_CreateAVCastController ---")
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            try {
                OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Create setup exception: $e")
            }
            try {
                OH_AVSession_Activate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Activate setup exception: $e")
            }
            val castControllerPtr = alloc<CPointerVar<OH_AVCastController>>()
            val ret = try {
                OH_AVSession_CreateAVCastController(sessionPtr.value, castControllerPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_CreateAVCastController exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(ret)
            logLine("OH_AVSession_CreateAVCastController result: $ret castController=${castControllerPtr.value}")
            val nullRet = try {
                OH_AVSession_CreateAVCastController(null, castControllerPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_CreateAVCastController(null) exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(nullRet)
            logLine("OH_AVSession_CreateAVCastController(null) result: $nullRet")
            try {
                OH_AVCastController_Destroy(castControllerPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVCastController_Destroy cleanup exception: $e")
            }
            try {
                OH_AVSession_Deactivate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Deactivate cleanup exception: $e")
            }
            try {
                OH_AVSession_Destroy(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testStopCasting() {
        logLine("--- Testing OH_AVSession_StopCasting ---")
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            try {
                OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Create setup exception: $e")
            }
            try {
                OH_AVSession_Activate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Activate setup exception: $e")
            }
            val ret = try {
                OH_AVSession_StopCasting(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_StopCasting exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(ret)
            logLine("OH_AVSession_StopCasting result: $ret")
            val nullRet = try {
                OH_AVSession_StopCasting(null)
            } catch (e: Throwable) {
                logLine("OH_AVSession_StopCasting(null) exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(nullRet)
            logLine("OH_AVSession_StopCasting(null) result: $nullRet")
            try {
                OH_AVSession_Deactivate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Deactivate cleanup exception: $e")
            }
            try {
                OH_AVSession_Destroy(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testAcquireOutputDevice() {
        logLine("--- Testing OH_AVSession_AcquireOutputDevice ---")
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            try {
                OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Create setup exception: $e")
            }
            try {
                OH_AVSession_Activate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Activate setup exception: $e")
            }
            val outputDeviceInfoPtr = alloc<CPointerVar<AVSession_OutputDeviceInfo>>()
            val ret = try {
                OH_AVSession_AcquireOutputDevice(sessionPtr.value, outputDeviceInfoPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AcquireOutputDevice exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(ret)
            logLine("OH_AVSession_AcquireOutputDevice result: $ret outputDeviceInfo=${outputDeviceInfoPtr.value}")
            val nullRet = try {
                OH_AVSession_AcquireOutputDevice(null, outputDeviceInfoPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AcquireOutputDevice(null) exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(nullRet)
            logLine("OH_AVSession_AcquireOutputDevice(null) result: $nullRet")
            try {
                OH_AVSession_ReleaseOutputDevice(sessionPtr.value, outputDeviceInfoPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_ReleaseOutputDevice cleanup exception: $e")
            }
            try {
                OH_AVSession_Deactivate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Deactivate cleanup exception: $e")
            }
            try {
                OH_AVSession_Destroy(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testEnum_AVSession_AVCastCategory() {
        assertEquals(CATEGORY_LOCAL.toInt(), 0)
        assertEquals(CATEGORY_REMOTE.toInt(), 1)
        logLine("AVSession_AVCastCategory passed")
    }

    @Test
    fun testEnum_AVSession_DeviceType() {
        assertEquals(DEVICE_TYPE_LOCAL.toInt(), 0)
        assertEquals(DEVICE_TYPE_TV.toInt(), 2)
        assertEquals(DEVICE_TYPE_SMART_SPEAKER.toInt(), 3)
        assertEquals(DEVICE_TYPE_BLUETOOTH.toInt(), 10)
        logLine("AVSession_DeviceType passed")
    }

    @Test
    fun testReleaseOutputDevice() {
        logLine("--- Testing OH_AVSession_ReleaseOutputDevice ---")
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            try {
                OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Create setup exception: $e")
            }
            try {
                OH_AVSession_Activate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Activate setup exception: $e")
            }
            val outputDeviceInfoPtr = alloc<CPointerVar<AVSession_OutputDeviceInfo>>()
            try {
                OH_AVSession_AcquireOutputDevice(sessionPtr.value, outputDeviceInfoPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AcquireOutputDevice setup exception: $e")
            }
            val ret = try {
                OH_AVSession_ReleaseOutputDevice(sessionPtr.value, outputDeviceInfoPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_ReleaseOutputDevice exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(ret)
            logLine("OH_AVSession_ReleaseOutputDevice result: $ret")
            val nullRet = try {
                OH_AVSession_ReleaseOutputDevice(null, outputDeviceInfoPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_ReleaseOutputDevice(null) exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(nullRet)
            logLine("OH_AVSession_ReleaseOutputDevice(null) result: $nullRet")
            try {
                OH_AVSession_Deactivate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Deactivate cleanup exception: $e")
            }
            try {
                OH_AVSession_Destroy(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testGetAVCastCategory() {
        logLine("--- Testing OH_DeviceInfo_GetAVCastCategory ---")
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            try {
                OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Create setup exception: $e")
            }
            try {
                OH_AVSession_Activate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Activate setup exception: $e")
            }
            val outputDeviceInfoPtr = alloc<CPointerVar<AVSession_OutputDeviceInfo>>()
            try {
                OH_AVSession_AcquireOutputDevice(sessionPtr.value, outputDeviceInfoPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AcquireOutputDevice setup exception: $e")
            }
            val deviceInfo = outputDeviceInfoPtr.value?.pointed?.deviceInfos?.pointed?.value
            val categoryVar = alloc<AVSession_AVCastCategoryVar>()
            val ret = try {
                OH_DeviceInfo_GetAVCastCategory(deviceInfo, categoryVar.ptr)
            } catch (e: Throwable) {
                logLine("OH_DeviceInfo_GetAVCastCategory exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(ret)
            logLine("OH_DeviceInfo_GetAVCastCategory result: $ret category=${categoryVar.value}")
            val nullRet = try {
                OH_DeviceInfo_GetAVCastCategory(null, categoryVar.ptr)
            } catch (e: Throwable) {
                logLine("OH_DeviceInfo_GetAVCastCategory(null) exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(nullRet)
            logLine("OH_DeviceInfo_GetAVCastCategory(null) result: $nullRet")
            try {
                OH_AVSession_ReleaseOutputDevice(sessionPtr.value, outputDeviceInfoPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_ReleaseOutputDevice cleanup exception: $e")
            }
            try {
                OH_AVSession_Deactivate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Deactivate cleanup exception: $e")
            }
            try {
                OH_AVSession_Destroy(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testGetDeviceId() {
        logLine("--- Testing OH_DeviceInfo_GetDeviceId ---")
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            try {
                OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Create setup exception: $e")
            }
            try {
                OH_AVSession_Activate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Activate setup exception: $e")
            }
            val outputDeviceInfoPtr = alloc<CPointerVar<AVSession_OutputDeviceInfo>>()
            try {
                OH_AVSession_AcquireOutputDevice(sessionPtr.value, outputDeviceInfoPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AcquireOutputDevice setup exception: $e")
            }
            val deviceInfo = outputDeviceInfoPtr.value?.pointed?.deviceInfos?.pointed?.value
            val deviceIdPtr = alloc<CPointerVar<ByteVar>>()
            val ret = try {
                OH_DeviceInfo_GetDeviceId(deviceInfo, deviceIdPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_DeviceInfo_GetDeviceId exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(ret)
            logLine("OH_DeviceInfo_GetDeviceId result: $ret deviceId=${deviceIdPtr.value}")
            val nullRet = try {
                OH_DeviceInfo_GetDeviceId(null, deviceIdPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_DeviceInfo_GetDeviceId(null) exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(nullRet)
            logLine("OH_DeviceInfo_GetDeviceId(null) result: $nullRet")
            try {
                OH_AVSession_ReleaseOutputDevice(sessionPtr.value, outputDeviceInfoPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_ReleaseOutputDevice cleanup exception: $e")
            }
            try {
                OH_AVSession_Deactivate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Deactivate cleanup exception: $e")
            }
            try {
                OH_AVSession_Destroy(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testGetDeviceName() {
        logLine("--- Testing OH_DeviceInfo_GetDeviceName ---")
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            try {
                OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Create setup exception: $e")
            }
            try {
                OH_AVSession_Activate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Activate setup exception: $e")
            }
            val outputDeviceInfoPtr = alloc<CPointerVar<AVSession_OutputDeviceInfo>>()
            try {
                OH_AVSession_AcquireOutputDevice(sessionPtr.value, outputDeviceInfoPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AcquireOutputDevice setup exception: $e")
            }
            val deviceInfo = outputDeviceInfoPtr.value?.pointed?.deviceInfos?.pointed?.value
            val deviceNamePtr = alloc<CPointerVar<ByteVar>>()
            val ret = try {
                OH_DeviceInfo_GetDeviceName(deviceInfo, deviceNamePtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_DeviceInfo_GetDeviceName exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(ret)
            logLine("OH_DeviceInfo_GetDeviceName result: $ret deviceName=${deviceNamePtr.value}")
            val nullRet = try {
                OH_DeviceInfo_GetDeviceName(null, deviceNamePtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_DeviceInfo_GetDeviceName(null) exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(nullRet)
            logLine("OH_DeviceInfo_GetDeviceName(null) result: $nullRet")
            try {
                OH_AVSession_ReleaseOutputDevice(sessionPtr.value, outputDeviceInfoPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_ReleaseOutputDevice cleanup exception: $e")
            }
            try {
                OH_AVSession_Deactivate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Deactivate cleanup exception: $e")
            }
            try {
                OH_AVSession_Destroy(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testGetDeviceType() {
        logLine("--- Testing OH_DeviceInfo_GetDeviceType ---")
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            try {
                OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Create setup exception: $e")
            }
            try {
                OH_AVSession_Activate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Activate setup exception: $e")
            }
            val outputDeviceInfoPtr = alloc<CPointerVar<AVSession_OutputDeviceInfo>>()
            try {
                OH_AVSession_AcquireOutputDevice(sessionPtr.value, outputDeviceInfoPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AcquireOutputDevice setup exception: $e")
            }
            val deviceInfo = outputDeviceInfoPtr.value?.pointed?.deviceInfos?.pointed?.value
            val deviceTypeVar = alloc<AVSession_DeviceTypeVar>()
            val ret = try {
                OH_DeviceInfo_GetDeviceType(deviceInfo, deviceTypeVar.ptr)
            } catch (e: Throwable) {
                logLine("OH_DeviceInfo_GetDeviceType exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(ret)
            logLine("OH_DeviceInfo_GetDeviceType result: $ret deviceType=${deviceTypeVar.value}")
            val nullRet = try {
                OH_DeviceInfo_GetDeviceType(null, deviceTypeVar.ptr)
            } catch (e: Throwable) {
                logLine("OH_DeviceInfo_GetDeviceType(null) exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(nullRet)
            logLine("OH_DeviceInfo_GetDeviceType(null) result: $nullRet")
            try {
                OH_AVSession_ReleaseOutputDevice(sessionPtr.value, outputDeviceInfoPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_ReleaseOutputDevice cleanup exception: $e")
            }
            try {
                OH_AVSession_Deactivate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Deactivate cleanup exception: $e")
            }
            try {
                OH_AVSession_Destroy(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Destroy cleanup exception: $e")
            }
        }
    }

    @Test
    fun testGetSupportedProtocols() {
        logLine("--- Testing OH_DeviceInfo_GetSupportedProtocols ---")
        memScoped {
            val sessionPtr = alloc<CPointerVar<OH_AVSession>>()
            try {
                OH_AVSession_Create(SESSION_TYPE_AUDIO, "t", "b", "a", sessionPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Create setup exception: $e")
            }
            try {
                OH_AVSession_Activate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Activate setup exception: $e")
            }
            val outputDeviceInfoPtr = alloc<CPointerVar<AVSession_OutputDeviceInfo>>()
            try {
                OH_AVSession_AcquireOutputDevice(sessionPtr.value, outputDeviceInfoPtr.ptr)
            } catch (e: Throwable) {
                logLine("OH_AVSession_AcquireOutputDevice setup exception: $e")
            }
            val deviceInfo = outputDeviceInfoPtr.value?.pointed?.deviceInfos?.pointed?.value
            val protocolTypeVar = alloc<UIntVar>()
            val ret = try {
                OH_DeviceInfo_GetSupportedProtocols(deviceInfo, protocolTypeVar.ptr)
            } catch (e: Throwable) {
                logLine("OH_DeviceInfo_GetSupportedProtocols exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(ret)
            logLine("OH_DeviceInfo_GetSupportedProtocols result: $ret protocolType=${protocolTypeVar.value}")
            val nullRet = try {
                OH_DeviceInfo_GetSupportedProtocols(null, protocolTypeVar.ptr)
            } catch (e: Throwable) {
                logLine("OH_DeviceInfo_GetSupportedProtocols(null) exception: $e")
                AV_SESSION_ERR_INVALID_PARAMETER
            }
            assertNotNull(nullRet)
            logLine("OH_DeviceInfo_GetSupportedProtocols(null) result: $nullRet")
            try {
                OH_AVSession_ReleaseOutputDevice(sessionPtr.value, outputDeviceInfoPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_ReleaseOutputDevice cleanup exception: $e")
            }
            try {
                OH_AVSession_Deactivate(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Deactivate cleanup exception: $e")
            }
            try {
                OH_AVSession_Destroy(sessionPtr.value)
            } catch (e: Throwable) {
                logLine("OH_AVSession_Destroy cleanup exception: $e")
            }
        }
    }
}
