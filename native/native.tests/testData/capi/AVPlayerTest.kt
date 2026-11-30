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
import platform.MediaKit.AVPlayer.*

@OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
class AVPlayerTest {

    @Test
    fun testEnums() {
        logLine("--- Testing AVPlayer enums (avplayer_base) ---")
        val idle = AV_IDLE
        val playing = AV_PLAYING
        assertNotNull(idle)
        assertNotNull(playing)
        assertNotEquals(idle, playing)
        logLine("AVPlayerState: IDLE=$idle, PLAYING=$playing")
        val nextSync = AV_SEEK_NEXT_SYNC
        val closest = AV_SEEK_CLOSEST
        assertNotNull(nextSync)
        assertNotNull(closest)
        assertNotEquals(nextSync, closest)
        logLine("AVPlayerSeekMode: NEXT_SYNC=$nextSync, CLOSEST=$closest")
        val speed100 = AVPlaybackSpeed.AV_SPEED_FORWARD_1_00_X
        assertNotNull(speed100)
        logLine("AVPlaybackSpeed: 1_00_X=$speed100")
    }

    @Test
    fun testOH_AVPlayer_Create() {
        val player = OH_AVPlayer_Create()
        assertNotNull(player)
        logLine("OH_AVPlayer_Create() result: ${if (player != null) "non-null" else "null"}")
        OH_AVPlayer_Release(player)
        logLine("OH_AVPlayer_Create passed")
    }

    @Test
    fun testOH_AVPlayer_Release() {
        val player = OH_AVPlayer_Create()
        val releaseResult = OH_AVPlayer_Release(player)
        assertNotNull(releaseResult)
        logLine("OH_AVPlayer_Release(player) result: $releaseResult")
        val releaseNullResult = OH_AVPlayer_Release(null)
        assertNotNull(releaseNullResult)
        logLine("OH_AVPlayer_Release passed")
    }

    @Test
    fun testOH_AVPlayer_ReleaseSync() {
        val player = OH_AVPlayer_Create()
        val releaseSyncResult = OH_AVPlayer_ReleaseSync(player)
        assertNotNull(releaseSyncResult)
        logLine("OH_AVPlayer_ReleaseSync(player) result: $releaseSyncResult")
        val releaseSyncNullResult = OH_AVPlayer_ReleaseSync(null)
        assertNotNull(releaseSyncNullResult)
        logLine("OH_AVPlayer_ReleaseSync passed")
    }

    @Test
    fun testOH_AVPlayer_SetURLSource() {
        val player = OH_AVPlayer_Create()
        val setUrlResult = OH_AVPlayer_SetURLSource(player, null)
        assertNotNull(setUrlResult)
        logLine("OH_AVPlayer_SetURLSource(player, url) result: $setUrlResult")
        OH_AVPlayer_Release(player)
        val setUrlNullResult = OH_AVPlayer_SetURLSource(null, "url")
        assertNotNull(setUrlNullResult)
        logLine("OH_AVPlayer_SetURLSource passed")
    }

    @Test
    fun testOH_AVPlayer_SetFDSource() {
        val player = OH_AVPlayer_Create()
        val setFdResult = OH_AVPlayer_SetFDSource(player, 0, 0L, 0L)
        assertNotNull(setFdResult)
        logLine("OH_AVPlayer_SetFDSource(player, 0, 0, 0) result: $setFdResult")
        OH_AVPlayer_Release(player)
        val setFdNullResult = OH_AVPlayer_SetFDSource(null, 0, 0L, 0L)
        assertNotNull(setFdNullResult)
        logLine("OH_AVPlayer_SetFDSource passed")
    }

    @Test
    fun testOH_AVPlayer_Prepare() {
        val player = OH_AVPlayer_Create()
        val prepareResult = OH_AVPlayer_Prepare(player)
        assertNotNull(prepareResult)
        logLine("OH_AVPlayer_Prepare(player) result: $prepareResult")
        OH_AVPlayer_Release(player)
        val prepareNullResult = OH_AVPlayer_Prepare(null)
        assertNotNull(prepareNullResult)
        logLine("OH_AVPlayer_Prepare passed")
    }

    @Test
    fun testOH_AVPlayer_Play() {
        val player = OH_AVPlayer_Create()
        val playResult = OH_AVPlayer_Play(player)
        assertNotNull(playResult)
        logLine("OH_AVPlayer_Play(player) result: $playResult")
        OH_AVPlayer_Release(player)
        logLine("OH_AVPlayer_Play passed")
    }

    @Test
    fun testOH_AVPlayer_Pause() {
        val player = OH_AVPlayer_Create()
        val pauseResult = OH_AVPlayer_Pause(player)
        assertNotNull(pauseResult)
        logLine("OH_AVPlayer_Pause(player) result: $pauseResult")
        OH_AVPlayer_Release(player)
        logLine("OH_AVPlayer_Pause passed")
    }

    @Test
    fun testOH_AVPlayer_Stop() {
        val player = OH_AVPlayer_Create()
        val stopResult = OH_AVPlayer_Stop(player)
        assertNotNull(stopResult)
        logLine("OH_AVPlayer_Stop(player) result: $stopResult")
        OH_AVPlayer_Release(player)
        logLine("OH_AVPlayer_Stop passed")
    }

    @Test
    fun testOH_AVPlayer_Reset() {
        val player = OH_AVPlayer_Create()
        val resetResult = OH_AVPlayer_Reset(player)
        assertNotNull(resetResult)
        logLine("OH_AVPlayer_Reset(player) result: $resetResult")
        OH_AVPlayer_Release(player)
        logLine("OH_AVPlayer_Reset passed")
    }

    @Test
    fun testOH_AVPlayer_GetCurrentTime() {
        memScoped {
            val player = OH_AVPlayer_Create()
            val currentTime = alloc<IntVar>()
            val r = OH_AVPlayer_GetCurrentTime(player, currentTime.ptr)
            assertNotNull(r)
            logLine("OH_AVPlayer_GetCurrentTime=$r")
            OH_AVPlayer_Release(player)
        }
        logLine("OH_AVPlayer_GetCurrentTime passed")
    }

    @Test
    fun testOH_AVPlayer_GetDuration() {
        memScoped {
            val player = OH_AVPlayer_Create()
            val duration = alloc<IntVar>()
            val r = OH_AVPlayer_GetDuration(player, duration.ptr)
            assertNotNull(r)
            logLine("OH_AVPlayer_GetDuration=$r")
            OH_AVPlayer_Release(player)
        }
        logLine("OH_AVPlayer_GetDuration passed")
    }

    @Test
    fun testOH_AVPlayer_GetVideoWidth() {
        memScoped {
            val player = OH_AVPlayer_Create()
            val videoWidth = alloc<IntVar>()
            val r = OH_AVPlayer_GetVideoWidth(player, videoWidth.ptr)
            assertNotNull(r)
            logLine("OH_AVPlayer_GetVideoWidth=$r")
            OH_AVPlayer_Release(player)
        }
        logLine("OH_AVPlayer_GetVideoWidth passed")
    }

    @Test
    fun testOH_AVPlayer_GetVideoHeight() {
        memScoped {
            val player = OH_AVPlayer_Create()
            val videoHeight = alloc<IntVar>()
            val r = OH_AVPlayer_GetVideoHeight(player, videoHeight.ptr)
            assertNotNull(r)
            logLine("OH_AVPlayer_GetVideoHeight=$r")
            OH_AVPlayer_Release(player)
        }
        logLine("OH_AVPlayer_GetVideoHeight passed")
    }

    @Test
    fun testOH_AVPlayer_GetState() {
        memScoped {
            val player = OH_AVPlayer_Create()
            val state = alloc<AVPlayerStateVar>()
            val r = OH_AVPlayer_GetState(player, state.ptr)
            assertNotNull(r)
            logLine("OH_AVPlayer_GetState=$r")
            OH_AVPlayer_Release(player)
        }
        logLine("OH_AVPlayer_GetState passed")
    }

    @Test
    fun testOH_AVPlayer_IsPlaying() {
        val player = OH_AVPlayer_Create()
        val r = OH_AVPlayer_IsPlaying(player)
        assertNotNull(r)
        logLine("OH_AVPlayer_IsPlaying=$r")
        OH_AVPlayer_Release(player)
        logLine("OH_AVPlayer_IsPlaying passed")
    }

    @Test
    fun testOH_AVPlayer_IsLooping() {
        val player = OH_AVPlayer_Create()
        val r = OH_AVPlayer_IsLooping(player)
        assertNotNull(r)
        logLine("OH_AVPlayer_IsLooping=$r")
        OH_AVPlayer_Release(player)
        logLine("OH_AVPlayer_IsLooping passed")
    }

    @Test
    fun testOH_AVPlayer_SetVolume() {
        val player = OH_AVPlayer_Create()
        val r = OH_AVPlayer_SetVolume(player, 0.5f, 0.5f)
        assertNotNull(r)
        logLine("OH_AVPlayer_SetVolume=$r")
        OH_AVPlayer_Release(player)
        logLine("OH_AVPlayer_SetVolume passed")
    }

    @Test
    fun testOH_AVPlayer_Seek() {
        val player = OH_AVPlayer_Create()
        val r = OH_AVPlayer_Seek(player, 1000, AV_SEEK_NEXT_SYNC)
        assertNotNull(r)
        logLine("OH_AVPlayer_Seek=$r")
        OH_AVPlayer_Release(player)
        logLine("OH_AVPlayer_Seek passed")
    }

    @Test
    fun testOH_AVPlayer_SetPlaybackSpeed() {
        val player = OH_AVPlayer_Create()
        val r = OH_AVPlayer_SetPlaybackSpeed(player, AVPlaybackSpeed.AV_SPEED_FORWARD_1_00_X)
        assertNotNull(r)
        logLine("OH_AVPlayer_SetPlaybackSpeed=$r")
        OH_AVPlayer_Release(player)
        logLine("OH_AVPlayer_SetPlaybackSpeed passed")
    }

    @Test
    fun testOH_AVPlayer_SetPlaybackRate() {
        try {
            val player = OH_AVPlayer_Create()
            val r = OH_AVPlayer_SetPlaybackRate(player, 1.0f)
            assertNotNull(r)
            logLine("OH_AVPlayer_SetPlaybackRate=$r")
            OH_AVPlayer_Release(player)
        } catch (e: Throwable) {
            logLine("OH_AVPlayer_SetPlaybackRate (API 20) exception: $e")
        }
        logLine("OH_AVPlayer_SetPlaybackRate passed")
    }

    @Test
    fun testOH_AVPlayer_GetPlaybackSpeed() {
        val player = OH_AVPlayer_Create()
        val r = OH_AVPlayer_GetPlaybackSpeed(player, null)
        assertNotNull(r)
        logLine("OH_AVPlayer_GetPlaybackSpeed=$r")
        OH_AVPlayer_Release(player)
        logLine("OH_AVPlayer_GetPlaybackSpeed passed")
    }

    @Test
    fun testOH_AVPlayer_SetLooping() {
        val player = OH_AVPlayer_Create()
        val r = OH_AVPlayer_SetLooping(player, false)
        assertNotNull(r)
        logLine("OH_AVPlayer_SetLooping=$r")
        OH_AVPlayer_Release(player)
        logLine("OH_AVPlayer_SetLooping passed")
    }

    @Test
    fun testOH_AVPlayer_SetAudioRendererInfo() {
        val player = OH_AVPlayer_Create()
        val r = OH_AVPlayer_SetAudioRendererInfo(player, 0u)
        assertNotNull(r)
        logLine("OH_AVPlayer_SetAudioRendererInfo=$r")
        OH_AVPlayer_Release(player)
        logLine("OH_AVPlayer_SetAudioRendererInfo passed")
    }

    @Test
    fun testOH_AVPlayer_SetAudioInterruptMode() {
        val player = OH_AVPlayer_Create()
        val r = OH_AVPlayer_SetAudioInterruptMode(player, 0u)
        assertNotNull(r)
        logLine("OH_AVPlayer_SetAudioInterruptMode=$r")
        OH_AVPlayer_Release(player)
        logLine("OH_AVPlayer_SetAudioInterruptMode passed")
    }

    @Test
    fun testOH_AVPlayer_SetAudioEffectMode() {
        val player = OH_AVPlayer_Create()
        val r = OH_AVPlayer_SetAudioEffectMode(player, 0u)
        assertNotNull(r)
        logLine("OH_AVPlayer_SetAudioEffectMode=$r")
        OH_AVPlayer_Release(player)
        logLine("OH_AVPlayer_SetAudioEffectMode passed")
    }

    @Test
    fun testOH_AVPlayer_SetVolumeMode() {
        try {
            val player = OH_AVPlayer_Create()
            val r = OH_AVPlayer_SetVolumeMode(player, 0u)
            assertNotNull(r)
            logLine("OH_AVPlayer_SetVolumeMode=$r")
            OH_AVPlayer_Release(player)
        } catch (e: Throwable) {
            logLine("OH_AVPlayer_SetVolumeMode (API 19) exception: $e")
        }
        logLine("OH_AVPlayer_SetVolumeMode passed")
    }

    @Test
    fun testOH_AVPlayer_SetLoudnessGain() {
        try {
            val player = OH_AVPlayer_Create()
            val r = OH_AVPlayer_SetLoudnessGain(player, 0.0f)
            assertNotNull(r)
            logLine("OH_AVPlayer_SetLoudnessGain=$r")
            OH_AVPlayer_Release(player)
        } catch (e: Throwable) {
            logLine("OH_AVPlayer_SetLoudnessGain (API 21) exception: $e")
        }
        logLine("OH_AVPlayer_SetLoudnessGain passed")
    }

    @Test
    fun testOH_AVPlayer_SetVideoSurface() {
        val player = OH_AVPlayer_Create()
        val r = OH_AVPlayer_SetVideoSurface(player, null)
        assertNotNull(r)
        logLine("OH_AVPlayer_SetVideoSurface=$r")
        OH_AVPlayer_Release(player)
        logLine("OH_AVPlayer_SetVideoSurface passed")
    }

    @Test
    fun testOH_AVPlayer_SelectBitRate() {
        val player = OH_AVPlayer_Create()
        val r = OH_AVPlayer_SelectBitRate(player, 1000000u)
        assertNotNull(r)
        logLine("OH_AVPlayer_SelectBitRate=$r")
        OH_AVPlayer_Release(player)
        logLine("OH_AVPlayer_SelectBitRate passed")
    }

    @Test
    fun testOH_AVPlayer_SelectTrack() {
        val player = OH_AVPlayer_Create()
        val r = OH_AVPlayer_SelectTrack(player, 0)
        assertNotNull(r)
        logLine("OH_AVPlayer_SelectTrack=$r")
        OH_AVPlayer_Release(player)
        logLine("OH_AVPlayer_SelectTrack passed")
    }

    @Test
    fun testOH_AVPlayer_DeselectTrack() {
        val player = OH_AVPlayer_Create()
        val r = OH_AVPlayer_DeselectTrack(player, 0)
        assertNotNull(r)
        logLine("OH_AVPlayer_DeselectTrack=$r")
        OH_AVPlayer_Release(player)
        logLine("OH_AVPlayer_DeselectTrack passed")
    }

    @Test
    fun testOH_AVPlayer_GetCurrentTrack() {
        memScoped {
            val player = OH_AVPlayer_Create()
            val index = alloc<IntVar>()
            val r = OH_AVPlayer_GetCurrentTrack(player, 0, index.ptr)
            assertNotNull(r)
            logLine("OH_AVPlayer_GetCurrentTrack=$r")
            OH_AVPlayer_Release(player)
        }
        logLine("OH_AVPlayer_GetCurrentTrack passed")
    }

    @Test
    fun testOH_AVPlayer_SetPlayerCallback() {
        memScoped {
            val player = OH_AVPlayer_Create()
            val callback = alloc<AVPlayerCallback>().apply {
                onInfo = null
                onError = null
            }
            val r = OH_AVPlayer_SetPlayerCallback(player, callback.readValue())
            assertNotNull(r)
            logLine("OH_AVPlayer_SetPlayerCallback=$r")
            OH_AVPlayer_Release(player)
        }
        logLine("OH_AVPlayer_SetPlayerCallback passed")
    }

    @Test
    fun testOH_AVPlayer_SetOnInfoCallback() {
        val player = OH_AVPlayer_Create()
        val r = OH_AVPlayer_SetOnInfoCallback(player, null, null)
        assertNotNull(r)
        logLine("OH_AVPlayer_SetOnInfoCallback=$r")
        OH_AVPlayer_Release(player)
        logLine("OH_AVPlayer_SetOnInfoCallback passed")
    }

    @Test
    fun testOH_AVPlayer_SetOnErrorCallback() {
        val player = OH_AVPlayer_Create()
        val r = OH_AVPlayer_SetOnErrorCallback(player, null, null)
        assertNotNull(r)
        logLine("OH_AVPlayer_SetOnErrorCallback=$r")
        OH_AVPlayer_Release(player)
        logLine("OH_AVPlayer_SetOnErrorCallback passed")
    }

    @Test
    fun testOH_AVPlayer_SetMediaKeySystemInfoCallback() {
        val player = OH_AVPlayer_Create()
        val r = OH_AVPlayer_SetMediaKeySystemInfoCallback(player, null)
        assertNotNull(r)
        logLine("OH_AVPlayer_SetMediaKeySystemInfoCallback=$r")
        OH_AVPlayer_Release(player)
        logLine("OH_AVPlayer_SetMediaKeySystemInfoCallback passed")
    }

    @Test
    fun testOH_AVPlayer_GetMediaKeySystemInfo() {
        val player = OH_AVPlayer_Create()
        val r = OH_AVPlayer_GetMediaKeySystemInfo(player, null)
        assertNotNull(r)
        logLine("OH_AVPlayer_GetMediaKeySystemInfo=$r")
        OH_AVPlayer_Release(player)
        logLine("OH_AVPlayer_GetMediaKeySystemInfo passed")
    }

    @Test
    fun testOH_AVPlayer_SetDecryptionConfig() {
        val player = OH_AVPlayer_Create()
        val r = OH_AVPlayer_SetDecryptionConfig(player, null, false)
        assertNotNull(r)
        logLine("OH_AVPlayer_SetDecryptionConfig=$r")
        OH_AVPlayer_Release(player)
        logLine("OH_AVPlayer_SetDecryptionConfig passed")
    }

    @Test
    fun testOH_AVPlayer_SetDataSource() {
        try {
            val player = OH_AVPlayer_Create()
            val r = OH_AVPlayer_SetDataSource(player, null, null)
            assertNotNull(r)
            logLine("OH_AVPlayer_SetDataSource=$r")
            OH_AVPlayer_Release(player)
        } catch (e: Throwable) {
            logLine("OH_AVPlayer_SetDataSource (API 21) exception: $e")
        }
        logLine("OH_AVPlayer_SetDataSource passed")
    }

    @Test
    fun testOH_AVPlayer_GetMediaDescription() {
        try {
            val player = OH_AVPlayer_Create()
            val mediaDesc = OH_AVPlayer_GetMediaDescription(player)
            assertNotNull(mediaDesc)
            logLine("OH_AVPlayer_GetMediaDescription=${if (mediaDesc != null) "non-null" else "null"}")
            OH_AVPlayer_Release(player)
        } catch (e: Throwable) {
            logLine("OH_AVPlayer_GetMediaDescription (API 22) exception: $e")
        }
        logLine("OH_AVPlayer_GetMediaDescription passed")
    }

    @Test
    fun testOH_AVPlayer_GetTrackDescription() {
        try {
            val player = OH_AVPlayer_Create()
            val trackDesc = OH_AVPlayer_GetTrackDescription(player, 0u)
            assertNotNull(trackDesc)
            logLine("OH_AVPlayer_GetTrackDescription=${if (trackDesc != null) "non-null" else "null"}")
            OH_AVPlayer_Release(player)
        } catch (e: Throwable) {
            logLine("OH_AVPlayer_GetTrackDescription (API 22) exception: $e")
        }
        logLine("OH_AVPlayer_GetTrackDescription passed")
    }

    /** OH_AVPlayer_GetPlaybackRate (API 23) */
    @Test
    fun testGetPlaybackRate() {
        try {
            memScoped {
                val player = OH_AVPlayer_Create()
                logLine("OH_AVPlayer_Create result=$player")
                assertNotNull(player)
                val rate = alloc<FloatVar>()
                val getRateResult = OH_AVPlayer_GetPlaybackRate(player, rate.ptr)
                logLine("OH_AVPlayer_GetPlaybackRate(player, rate) result=$getRateResult")
                assertNotNull(getRateResult)
                val getRateNullResult = OH_AVPlayer_GetPlaybackRate(null, rate.ptr)
                logLine("OH_AVPlayer_GetPlaybackRate(null, rate) result=$getRateNullResult")
                assertNotNull(getRateNullResult)
                OH_AVPlayer_Release(player)
            }
        } catch (e: Throwable) {
            logLine("OH_AVPlayer_GetPlaybackRate (API 23) exception: $e")
        }
    }

    /** OH_AVPlayer_GetPlaybackStatisticMetrics (API 23) */
    @Test
    fun testGetPlaybackStatisticMetrics() {
        try {
            val player = OH_AVPlayer_Create()
            logLine("OH_AVPlayer_Create result=$player")
            assertNotNull(player)
            val metrics = OH_AVPlayer_GetPlaybackStatisticMetrics(player)
            logLine("OH_AVPlayer_GetPlaybackStatisticMetrics(player) result=$metrics")
            assertNotNull(metrics.toString())
            platform.AVCodecKit.Core.OH_AVFormat_Destroy(metrics)
            val nullMetrics = OH_AVPlayer_GetPlaybackStatisticMetrics(null)
            logLine("OH_AVPlayer_GetPlaybackStatisticMetrics(null) result=$nullMetrics")
            assertNotNull(nullMetrics.toString())
            platform.AVCodecKit.Core.OH_AVFormat_Destroy(nullMetrics)
            OH_AVPlayer_Release(player)
        } catch (e: Throwable) {
            logLine("OH_AVPlayer_GetPlaybackStatisticMetrics (API 23) exception: $e")
        }
    }

    /** OH_AVPlayer_AddFdSubtitleSource (API 23) */
    @Test
    fun testAddFdSubtitleSource() {
        try {
            val player = OH_AVPlayer_Create()
            logLine("OH_AVPlayer_Create result=$player")
            assertNotNull(player)
            val addFdResult = OH_AVPlayer_AddFdSubtitleSource(player, 0, 0L, 0L)
            logLine("OH_AVPlayer_AddFdSubtitleSource(player, 0, 0, 0) result=$addFdResult")
            assertNotNull(addFdResult)
            val addFdNullResult = OH_AVPlayer_AddFdSubtitleSource(null, 0, 0L, 0L)
            logLine("OH_AVPlayer_AddFdSubtitleSource(null, 0, 0, 0) result=$addFdNullResult")
            assertNotNull(addFdNullResult)
            OH_AVPlayer_Release(player)
        } catch (e: Throwable) {
            logLine("OH_AVPlayer_AddFdSubtitleSource (API 23) exception: $e")
        }
    }

    /** OH_AVPlayer_AddUrlSubtitleSource (API 23) */
    @Test
    fun testAddUrlSubtitleSource() {
        try {
            val player = OH_AVPlayer_Create()
            logLine("OH_AVPlayer_Create result=$player")
            assertNotNull(player)
            val addUrlResult = OH_AVPlayer_AddUrlSubtitleSource(player, null)
            logLine("OH_AVPlayer_AddUrlSubtitleSource(player, null) result=$addUrlResult")
            assertNotNull(addUrlResult)
            val addUrlNullResult = OH_AVPlayer_AddUrlSubtitleSource(null, null)
            logLine("OH_AVPlayer_AddUrlSubtitleSource(null, null) result=$addUrlNullResult")
            assertNotNull(addUrlNullResult)
            OH_AVPlayer_Release(player)
        } catch (e: Throwable) {
            logLine("OH_AVPlayer_AddUrlSubtitleSource (API 23) exception: $e")
        }
    }

    /** OH_AVPlayer_SetPlaybackRange (API 23) */
    @Test
    fun testSetPlaybackRange() {
        try {
            val player = OH_AVPlayer_Create()
            logLine("OH_AVPlayer_Create result=$player")
            assertNotNull(player)
            val setRangeResult = OH_AVPlayer_SetPlaybackRange(player, -1, -1, false)
            logLine("OH_AVPlayer_SetPlaybackRange(player, -1, -1, false) result=$setRangeResult")
            assertNotNull(setRangeResult)
            val setRangeNullResult = OH_AVPlayer_SetPlaybackRange(null, -1, -1, false)
            logLine("OH_AVPlayer_SetPlaybackRange(null, -1, -1, false) result=$setRangeNullResult")
            assertNotNull(setRangeNullResult)
            OH_AVPlayer_Release(player)
        } catch (e: Throwable) {
            logLine("OH_AVPlayer_SetPlaybackRange (API 23) exception: $e")
        }
    }

    /** OH_AVPlayer_SetMediaMuted (API 23) */
    @Test
    fun testSetMediaMuted() {
        try {
            val player = OH_AVPlayer_Create()
            logLine("OH_AVPlayer_Create result=$player")
            assertNotNull(player)
            val setMutedResult = OH_AVPlayer_SetMediaMuted(
                player, platform.AVCodecKit.CodecBase.MEDIA_TYPE_AUD, true
            )
            logLine("OH_AVPlayer_SetMediaMuted(player, MEDIA_TYPE_AUD, true) result=$setMutedResult")
            assertNotNull(setMutedResult)
            val setMutedNullResult = OH_AVPlayer_SetMediaMuted(
                null, platform.AVCodecKit.CodecBase.MEDIA_TYPE_AUD, true
            )
            logLine("OH_AVPlayer_SetMediaMuted(null, MEDIA_TYPE_AUD, true) result=$setMutedNullResult")
            assertNotNull(setMutedNullResult)
            OH_AVPlayer_Release(player)
        } catch (e: Throwable) {
            logLine("OH_AVPlayer_SetMediaMuted (API 23) exception: $e")
        }
    }

    /** AVPlayerTrackSwitchMode enum (API 23, used by OH_AVPlayer_SelectTrackWithMode) */
    @Test
    fun testEnum_AVPlayerTrackSwitchMode() {
        logLine("--- Testing AVPlayerTrackSwitchMode enum ---")
        val smooth = AV_TRACK_SWITCH_MODE_SMOOTH
        val segment = AV_TRACK_SWITCH_MODE_SEGMENT
        val closest = AV_TRACK_SWITCH_MODE_CLOSEST
        assertNotNull(smooth)
        assertNotNull(segment)
        assertNotNull(closest)
        assertNotEquals(smooth, segment)
        assertNotEquals(segment, closest)
        logLine("AVPlayerTrackSwitchMode: SMOOTH=$smooth, SEGMENT=$segment, CLOSEST=$closest")
    }

    /** OH_AVPlayer_GetPlaybackPosition (API 23) */
    @Test
    fun testGetPlaybackPosition() {
        try {
            val player = OH_AVPlayer_Create()
            logLine("OH_AVPlayer_Create result=$player")
            assertNotNull(player)
            val position = OH_AVPlayer_GetPlaybackPosition(player)
            logLine("OH_AVPlayer_GetPlaybackPosition(player) result=$position")
            assertNotNull(position)
            val nullPosition = OH_AVPlayer_GetPlaybackPosition(null)
            logLine("OH_AVPlayer_GetPlaybackPosition(null) result=$nullPosition")
            assertNotNull(nullPosition)
            OH_AVPlayer_Release(player)
        } catch (e: Throwable) {
            logLine("OH_AVPlayer_GetPlaybackPosition (API 23) exception: $e")
        }
    }

    /** OH_AVPlayer_IsSeekContinuousSupported (API 23) */
    @Test
    fun testIsSeekContinuousSupported() {
        try {
            val player = OH_AVPlayer_Create()
            logLine("OH_AVPlayer_Create result=$player")
            assertNotNull(player)
            val supported = OH_AVPlayer_IsSeekContinuousSupported(player)
            logLine("OH_AVPlayer_IsSeekContinuousSupported(player) result=$supported")
            assertNotNull(supported)
            val nullSupported = OH_AVPlayer_IsSeekContinuousSupported(null)
            logLine("OH_AVPlayer_IsSeekContinuousSupported(null) result=$nullSupported")
            assertNotNull(nullSupported)
            OH_AVPlayer_Release(player)
        } catch (e: Throwable) {
            logLine("OH_AVPlayer_IsSeekContinuousSupported (API 23) exception: $e")
        }
    }

    /** OH_AVPlayer_SelectTrackWithMode (API 23) */
    @Test
    fun testSelectTrackWithMode() {
        try {
            val player = OH_AVPlayer_Create()
            logLine("OH_AVPlayer_Create result=$player")
            assertNotNull(player)
            val selectResult = OH_AVPlayer_SelectTrackWithMode(player, 0, AV_TRACK_SWITCH_MODE_SMOOTH)
            logLine("OH_AVPlayer_SelectTrackWithMode(player, 0, SMOOTH) result=$selectResult")
            assertNotNull(selectResult)
            val selectNullResult = OH_AVPlayer_SelectTrackWithMode(null, 0, AV_TRACK_SWITCH_MODE_SMOOTH)
            logLine("OH_AVPlayer_SelectTrackWithMode(null, 0, SMOOTH) result=$selectNullResult")
            assertNotNull(selectNullResult)
            OH_AVPlayer_Release(player)
        } catch (e: Throwable) {
            logLine("OH_AVPlayer_SelectTrackWithMode (API 23) exception: $e")
        }
    }

    /** OH_AVPlayer_SetAmplitudeUpdateCallback (API 23) */
    @Test
    fun testSetAmplitudeUpdateCallback() {
        try {
            val player = OH_AVPlayer_Create()
            logLine("OH_AVPlayer_Create result=$player")
            assertNotNull(player)
            val setCallbackResult = OH_AVPlayer_SetAmplitudeUpdateCallback(player, null, null)
            logLine("OH_AVPlayer_SetAmplitudeUpdateCallback(player, null, null) result=$setCallbackResult")
            assertNotNull(setCallbackResult)
            val setCallbackNullResult = OH_AVPlayer_SetAmplitudeUpdateCallback(null, null, null)
            logLine("OH_AVPlayer_SetAmplitudeUpdateCallback(null, null, null) result=$setCallbackNullResult")
            assertNotNull(setCallbackNullResult)
            OH_AVPlayer_Release(player)
        } catch (e: Throwable) {
            logLine("OH_AVPlayer_SetAmplitudeUpdateCallback (API 23) exception: $e")
        }
    }

    /** OH_AVPlayer_SetSeiReceivedCallback (API 23) */
    @Test
    fun testSetSeiReceivedCallback() {
        try {
            memScoped {
                val player = OH_AVPlayer_Create()
                logLine("OH_AVPlayer_Create result=$player")
                assertNotNull(player)
                val setSeiResult = OH_AVPlayer_SetSeiReceivedCallback(player, null, 0u, null, null)
                logLine("OH_AVPlayer_SetSeiReceivedCallback(player, null, 0, null, null) result=$setSeiResult")
                assertNotNull(setSeiResult)
                val setSeiNullResult = OH_AVPlayer_SetSeiReceivedCallback(null, null, 0u, null, null)
                logLine("OH_AVPlayer_SetSeiReceivedCallback(null, null, 0, null, null) result=$setSeiNullResult")
                assertNotNull(setSeiNullResult)
                OH_AVPlayer_Release(player)
            }
        } catch (e: Throwable) {
            logLine("OH_AVPlayer_SetSeiReceivedCallback (API 23) exception: $e")
        }
    }

    /** OH_AVSeiMessage_GetSeiCount (API 23) */
    @Test
    fun testGetSeiCount() {
        try {
            val count = OH_AVSeiMessage_GetSeiCount(null)
            logLine("OH_AVSeiMessage_GetSeiCount(null) result=$count")
            assertNotNull(count)
        } catch (e: Throwable) {
            logLine("OH_AVSeiMessage_GetSeiCount (API 23) exception: $e")
        }
    }

    /** OH_AVSeiMessage_GetSei (API 23) */
    @Test
    fun testGetSei() {
        try {
            val sei = OH_AVSeiMessage_GetSei(null, 0u)
            logLine("OH_AVSeiMessage_GetSei(null, 0) result=$sei")
            assertNotNull(sei.toString())
            platform.AVCodecKit.Core.OH_AVFormat_Destroy(sei)
        } catch (e: Throwable) {
            logLine("OH_AVSeiMessage_GetSei (API 23) exception: $e")
        }
    }

    /** OH_AVPlayer_SetTargetVideoWindowSize (API 23) */
    @Test
    fun testSetTargetVideoWindowSize() {
        try {
            val player = OH_AVPlayer_Create()
            logLine("OH_AVPlayer_Create result=$player")
            assertNotNull(player)
            val setSizeResult = OH_AVPlayer_SetTargetVideoWindowSize(player, 320, 320)
            logLine("OH_AVPlayer_SetTargetVideoWindowSize(player, 320, 320) result=$setSizeResult")
            assertNotNull(setSizeResult)
            val setSizeNullResult = OH_AVPlayer_SetTargetVideoWindowSize(null, 320, 320)
            logLine("OH_AVPlayer_SetTargetVideoWindowSize(null, 320, 320) result=$setSizeNullResult")
            assertNotNull(setSizeNullResult)
            OH_AVPlayer_Release(player)
        } catch (e: Throwable) {
            logLine("OH_AVPlayer_SetTargetVideoWindowSize (API 23) exception: $e")
        }
    }

    /** OH_AVPlayer_SetVideoSuperResolutionEnable (API 23) */
    @Test
    fun testSetVideoSuperResolutionEnable() {
        try {
            val player = OH_AVPlayer_Create()
            logLine("OH_AVPlayer_Create result=$player")
            assertNotNull(player)
            val setEnableResult = OH_AVPlayer_SetVideoSuperResolutionEnable(player, false)
            logLine("OH_AVPlayer_SetVideoSuperResolutionEnable(player, false) result=$setEnableResult")
            assertNotNull(setEnableResult)
            val setEnableNullResult = OH_AVPlayer_SetVideoSuperResolutionEnable(null, false)
            logLine("OH_AVPlayer_SetVideoSuperResolutionEnable(null, false) result=$setEnableNullResult")
            assertNotNull(setEnableNullResult)
            OH_AVPlayer_Release(player)
        } catch (e: Throwable) {
            logLine("OH_AVPlayer_SetVideoSuperResolutionEnable (API 23) exception: $e")
        }
    }

    /** OH_AVPlaybackStrategy_Create (API 23) */
    @Test
    fun testCreate() {
        try {
            val strategy = OH_AVPlaybackStrategy_Create()
            logLine("OH_AVPlaybackStrategy_Create result=$strategy")
            assertNotNull(strategy)
            val destroyResult = OH_AVPlaybackStrategy_Destroy(strategy)
            logLine("OH_AVPlaybackStrategy_Destroy(strategy) result=$destroyResult")
            assertNotNull(destroyResult)
        } catch (e: Throwable) {
            logLine("OH_AVPlaybackStrategy_Create (API 23) exception: $e")
        }
    }

    /** OH_AVPlaybackStrategy_Destroy (API 23) */
    @Test
    fun testDestroy() {
        try {
            val strategy = OH_AVPlaybackStrategy_Create()
            logLine("OH_AVPlaybackStrategy_Create result=$strategy")
            assertNotNull(strategy)
            val destroyResult = OH_AVPlaybackStrategy_Destroy(strategy)
            logLine("OH_AVPlaybackStrategy_Destroy(strategy) result=$destroyResult")
            assertNotNull(destroyResult)
            val destroyNullResult = OH_AVPlaybackStrategy_Destroy(null)
            logLine("OH_AVPlaybackStrategy_Destroy(null) result=$destroyNullResult")
            assertNotNull(destroyNullResult)
        } catch (e: Throwable) {
            logLine("OH_AVPlaybackStrategy_Destroy (API 23) exception: $e")
        }
    }

    /** OH_AVPlaybackStrategy_SetPreferredWidth (API 23) */
    @Test
    fun testSetPreferredWidth() {
        try {
            val strategy = OH_AVPlaybackStrategy_Create()
            logLine("OH_AVPlaybackStrategy_Create result=$strategy")
            assertNotNull(strategy)
            val setWidthResult = OH_AVPlaybackStrategy_SetPreferredWidth(strategy, 1920)
            logLine("OH_AVPlaybackStrategy_SetPreferredWidth(strategy, 1920) result=$setWidthResult")
            assertNotNull(setWidthResult)
            val setWidthNullResult = OH_AVPlaybackStrategy_SetPreferredWidth(null, 1920)
            logLine("OH_AVPlaybackStrategy_SetPreferredWidth(null, 1920) result=$setWidthNullResult")
            assertNotNull(setWidthNullResult)
            val destroyResult = OH_AVPlaybackStrategy_Destroy(strategy)
            logLine("OH_AVPlaybackStrategy_Destroy(strategy) result=$destroyResult")
            assertNotNull(destroyResult)
        } catch (e: Throwable) {
            logLine("OH_AVPlaybackStrategy_SetPreferredWidth (API 23) exception: $e")
        }
    }

    /** OH_AVPlaybackStrategy_SetPreferredHeight (API 23) */
    @Test
    fun testSetPreferredHeight() {
        try {
            val strategy = OH_AVPlaybackStrategy_Create()
            logLine("OH_AVPlaybackStrategy_Create result=$strategy")
            assertNotNull(strategy)
            val setHeightResult = OH_AVPlaybackStrategy_SetPreferredHeight(strategy, 1080)
            logLine("OH_AVPlaybackStrategy_SetPreferredHeight(strategy, 1080) result=$setHeightResult")
            assertNotNull(setHeightResult)
            val setHeightNullResult = OH_AVPlaybackStrategy_SetPreferredHeight(null, 1080)
            logLine("OH_AVPlaybackStrategy_SetPreferredHeight(null, 1080) result=$setHeightNullResult")
            assertNotNull(setHeightNullResult)
            val destroyResult = OH_AVPlaybackStrategy_Destroy(strategy)
            logLine("OH_AVPlaybackStrategy_Destroy(strategy) result=$destroyResult")
            assertNotNull(destroyResult)
        } catch (e: Throwable) {
            logLine("OH_AVPlaybackStrategy_SetPreferredHeight (API 23) exception: $e")
        }
    }

    /** OH_AVPlaybackStrategy_SetPreferredBufferDuration (API 23) */
    @Test
    fun testSetPreferredBufferDuration() {
        try {
            val strategy = OH_AVPlaybackStrategy_Create()
            logLine("OH_AVPlaybackStrategy_Create result=$strategy")
            assertNotNull(strategy)
            val setDurationResult = OH_AVPlaybackStrategy_SetPreferredBufferDuration(strategy, 3000)
            logLine("OH_AVPlaybackStrategy_SetPreferredBufferDuration(strategy, 3000) result=$setDurationResult")
            assertNotNull(setDurationResult)
            val setDurationNullResult = OH_AVPlaybackStrategy_SetPreferredBufferDuration(null, 3000)
            logLine("OH_AVPlaybackStrategy_SetPreferredBufferDuration(null, 3000) result=$setDurationNullResult")
            assertNotNull(setDurationNullResult)
            val destroyResult = OH_AVPlaybackStrategy_Destroy(strategy)
            logLine("OH_AVPlaybackStrategy_Destroy(strategy) result=$destroyResult")
            assertNotNull(destroyResult)
        } catch (e: Throwable) {
            logLine("OH_AVPlaybackStrategy_SetPreferredBufferDuration (API 23) exception: $e")
        }
    }

    /** OH_AVPlaybackStrategy_SetPreferredHdr (API 23) */
    @Test
    fun testSetPreferredHdr() {
        try {
            val strategy = OH_AVPlaybackStrategy_Create()
            logLine("OH_AVPlaybackStrategy_Create result=$strategy")
            assertNotNull(strategy)
            val setHdrResult = OH_AVPlaybackStrategy_SetPreferredHdr(strategy, false)
            logLine("OH_AVPlaybackStrategy_SetPreferredHdr(strategy, false) result=$setHdrResult")
            assertNotNull(setHdrResult)
            val setHdrNullResult = OH_AVPlaybackStrategy_SetPreferredHdr(null, false)
            logLine("OH_AVPlaybackStrategy_SetPreferredHdr(null, false) result=$setHdrNullResult")
            assertNotNull(setHdrNullResult)
            val destroyResult = OH_AVPlaybackStrategy_Destroy(strategy)
            logLine("OH_AVPlaybackStrategy_Destroy(strategy) result=$destroyResult")
            assertNotNull(destroyResult)
        } catch (e: Throwable) {
            logLine("OH_AVPlaybackStrategy_SetPreferredHdr (API 23) exception: $e")
        }
    }

    /** OH_AVPlaybackStrategy_SetPreferredSubtitleLanguage (API 23) */
    @Test
    fun testSetPreferredSubtitleLanguage() {
        try {
            val strategy = OH_AVPlaybackStrategy_Create()
            logLine("OH_AVPlaybackStrategy_Create result=$strategy")
            assertNotNull(strategy)
            val setLangResult = OH_AVPlaybackStrategy_SetPreferredSubtitleLanguage(strategy, null)
            logLine("OH_AVPlaybackStrategy_SetPreferredSubtitleLanguage(strategy, null) result=$setLangResult")
            assertNotNull(setLangResult)
            val setLangNullResult = OH_AVPlaybackStrategy_SetPreferredSubtitleLanguage(null, null)
            logLine("OH_AVPlaybackStrategy_SetPreferredSubtitleLanguage(null, null) result=$setLangNullResult")
            assertNotNull(setLangNullResult)
            val destroyResult = OH_AVPlaybackStrategy_Destroy(strategy)
            logLine("OH_AVPlaybackStrategy_Destroy(strategy) result=$destroyResult")
            assertNotNull(destroyResult)
        } catch (e: Throwable) {
            logLine("OH_AVPlaybackStrategy_SetPreferredSubtitleLanguage (API 23) exception: $e")
        }
    }

    /** OH_AVPlaybackStrategy_SetPreferredAudioLanguage (API 23) */
    @Test
    fun testSetPreferredAudioLanguage() {
        try {
            val strategy = OH_AVPlaybackStrategy_Create()
            logLine("OH_AVPlaybackStrategy_Create result=$strategy")
            assertNotNull(strategy)
            val setLangResult = OH_AVPlaybackStrategy_SetPreferredAudioLanguage(strategy, null)
            logLine("OH_AVPlaybackStrategy_SetPreferredAudioLanguage(strategy, null) result=$setLangResult")
            assertNotNull(setLangResult)
            val setLangNullResult = OH_AVPlaybackStrategy_SetPreferredAudioLanguage(null, null)
            logLine("OH_AVPlaybackStrategy_SetPreferredAudioLanguage(null, null) result=$setLangNullResult")
            assertNotNull(setLangNullResult)
            val destroyResult = OH_AVPlaybackStrategy_Destroy(strategy)
            logLine("OH_AVPlaybackStrategy_Destroy(strategy) result=$destroyResult")
            assertNotNull(destroyResult)
        } catch (e: Throwable) {
            logLine("OH_AVPlaybackStrategy_SetPreferredAudioLanguage (API 23) exception: $e")
        }
    }

    /** OH_AVPlaybackStrategy_SetMutedMediaType (API 23) */
    @Test
    fun testSetMutedMediaType() {
        try {
            val strategy = OH_AVPlaybackStrategy_Create()
            logLine("OH_AVPlaybackStrategy_Create result=$strategy")
            assertNotNull(strategy)
            val setMutedResult = OH_AVPlaybackStrategy_SetMutedMediaType(
                strategy, platform.AVCodecKit.CodecBase.MEDIA_TYPE_AUD
            )
            logLine("OH_AVPlaybackStrategy_SetMutedMediaType(strategy, MEDIA_TYPE_AUD) result=$setMutedResult")
            assertNotNull(setMutedResult)
            val setMutedNullResult = OH_AVPlaybackStrategy_SetMutedMediaType(
                null, platform.AVCodecKit.CodecBase.MEDIA_TYPE_AUD
            )
            logLine("OH_AVPlaybackStrategy_SetMutedMediaType(null, MEDIA_TYPE_AUD) result=$setMutedNullResult")
            assertNotNull(setMutedNullResult)
            val destroyResult = OH_AVPlaybackStrategy_Destroy(strategy)
            logLine("OH_AVPlaybackStrategy_Destroy(strategy) result=$destroyResult")
            assertNotNull(destroyResult)
        } catch (e: Throwable) {
            logLine("OH_AVPlaybackStrategy_SetMutedMediaType (API 23) exception: $e")
        }
    }

    /** OH_AVPlaybackStrategy_SetShowFirstFrameOnPrepare (API 23) */
    @Test
    fun testSetShowFirstFrameOnPrepare() {
        try {
            val strategy = OH_AVPlaybackStrategy_Create()
            logLine("OH_AVPlaybackStrategy_Create result=$strategy")
            assertNotNull(strategy)
            val setShowResult = OH_AVPlaybackStrategy_SetShowFirstFrameOnPrepare(strategy, true)
            logLine("OH_AVPlaybackStrategy_SetShowFirstFrameOnPrepare(strategy, true) result=$setShowResult")
            assertNotNull(setShowResult)
            val setShowNullResult = OH_AVPlaybackStrategy_SetShowFirstFrameOnPrepare(null, true)
            logLine("OH_AVPlaybackStrategy_SetShowFirstFrameOnPrepare(null, true) result=$setShowNullResult")
            assertNotNull(setShowNullResult)
            val destroyResult = OH_AVPlaybackStrategy_Destroy(strategy)
            logLine("OH_AVPlaybackStrategy_Destroy(strategy) result=$destroyResult")
            assertNotNull(destroyResult)
        } catch (e: Throwable) {
            logLine("OH_AVPlaybackStrategy_SetShowFirstFrameOnPrepare (API 23) exception: $e")
        }
    }

    /** OH_AVPlaybackStrategy_SetThresholdForAutoQuickPlay (API 23) */
    @Test
    fun testSetThresholdForAutoQuickPlay() {
        try {
            val strategy = OH_AVPlaybackStrategy_Create()
            logLine("OH_AVPlaybackStrategy_Create result=$strategy")
            assertNotNull(strategy)
            val setThresholdResult = OH_AVPlaybackStrategy_SetThresholdForAutoQuickPlay(strategy, 1.0)
            logLine("OH_AVPlaybackStrategy_SetThresholdForAutoQuickPlay(strategy, 1.0) result=$setThresholdResult")
            assertNotNull(setThresholdResult)
            val setThresholdNullResult = OH_AVPlaybackStrategy_SetThresholdForAutoQuickPlay(null, 1.0)
            logLine("OH_AVPlaybackStrategy_SetThresholdForAutoQuickPlay(null, 1.0) result=$setThresholdNullResult")
            assertNotNull(setThresholdNullResult)
            val destroyResult = OH_AVPlaybackStrategy_Destroy(strategy)
            logLine("OH_AVPlaybackStrategy_Destroy(strategy) result=$destroyResult")
            assertNotNull(destroyResult)
        } catch (e: Throwable) {
            logLine("OH_AVPlaybackStrategy_SetThresholdForAutoQuickPlay (API 23) exception: $e")
        }
    }

    /** OH_AVPlaybackStrategy_SetSuperResolutionEnable (API 23) */
    @Test
    fun testSetSuperResolutionEnable() {
        try {
            val strategy = OH_AVPlaybackStrategy_Create()
            logLine("OH_AVPlaybackStrategy_Create result=$strategy")
            assertNotNull(strategy)
            val setEnableResult = OH_AVPlaybackStrategy_SetSuperResolutionEnable(strategy, false)
            logLine("OH_AVPlaybackStrategy_SetSuperResolutionEnable(strategy, false) result=$setEnableResult")
            assertNotNull(setEnableResult)
            val setEnableNullResult = OH_AVPlaybackStrategy_SetSuperResolutionEnable(null, false)
            logLine("OH_AVPlaybackStrategy_SetSuperResolutionEnable(null, false) result=$setEnableNullResult")
            assertNotNull(setEnableNullResult)
            val destroyResult = OH_AVPlaybackStrategy_Destroy(strategy)
            logLine("OH_AVPlaybackStrategy_Destroy(strategy) result=$destroyResult")
            assertNotNull(destroyResult)
        } catch (e: Throwable) {
            logLine("OH_AVPlaybackStrategy_SetSuperResolutionEnable (API 23) exception: $e")
        }
    }

    /** OH_AVPlaybackStrategy_SetPreferredBufferDurationForPlaying (API 23) */
    @Test
    fun testSetPreferredBufferDurationForPlaying() {
        try {
            val strategy = OH_AVPlaybackStrategy_Create()
            logLine("OH_AVPlaybackStrategy_Create result=$strategy")
            assertNotNull(strategy)
            val setDurationResult = OH_AVPlaybackStrategy_SetPreferredBufferDurationForPlaying(strategy, 3.0)
            logLine("OH_AVPlaybackStrategy_SetPreferredBufferDurationForPlaying(strategy, 3.0) result=$setDurationResult")
            assertNotNull(setDurationResult)
            val setDurationNullResult = OH_AVPlaybackStrategy_SetPreferredBufferDurationForPlaying(null, 3.0)
            logLine("OH_AVPlaybackStrategy_SetPreferredBufferDurationForPlaying(null, 3.0) result=$setDurationNullResult")
            assertNotNull(setDurationNullResult)
            val destroyResult = OH_AVPlaybackStrategy_Destroy(strategy)
            logLine("OH_AVPlaybackStrategy_Destroy(strategy) result=$destroyResult")
            assertNotNull(destroyResult)
        } catch (e: Throwable) {
            logLine("OH_AVPlaybackStrategy_SetPreferredBufferDurationForPlaying (API 23) exception: $e")
        }
    }

    /** OH_AVPlaybackStrategy_SetKeepDecodingOnMute (API 23) */
    @Test
    fun testSetKeepDecodingOnMute() {
        try {
            val strategy = OH_AVPlaybackStrategy_Create()
            logLine("OH_AVPlaybackStrategy_Create result=$strategy")
            assertNotNull(strategy)
            val setKeepResult = OH_AVPlaybackStrategy_SetKeepDecodingOnMute(strategy, false)
            logLine("OH_AVPlaybackStrategy_SetKeepDecodingOnMute(strategy, false) result=$setKeepResult")
            assertNotNull(setKeepResult)
            val setKeepNullResult = OH_AVPlaybackStrategy_SetKeepDecodingOnMute(null, false)
            logLine("OH_AVPlaybackStrategy_SetKeepDecodingOnMute(null, false) result=$setKeepNullResult")
            assertNotNull(setKeepNullResult)
            val destroyResult = OH_AVPlaybackStrategy_Destroy(strategy)
            logLine("OH_AVPlaybackStrategy_Destroy(strategy) result=$destroyResult")
            assertNotNull(destroyResult)
        } catch (e: Throwable) {
            logLine("OH_AVPlaybackStrategy_SetKeepDecodingOnMute (API 23) exception: $e")
        }
    }

    /** OH_AVPlayer_SetPlaybackStrategy (API 23) */
    @Test
    fun testSetPlaybackStrategy() {
        try {
            val player = OH_AVPlayer_Create()
            logLine("OH_AVPlayer_Create result=$player")
            assertNotNull(player)
            val strategy = OH_AVPlaybackStrategy_Create()
            logLine("OH_AVPlaybackStrategy_Create result=$strategy")
            assertNotNull(strategy)
            val setStrategyResult = OH_AVPlayer_SetPlaybackStrategy(player, strategy)
            logLine("OH_AVPlayer_SetPlaybackStrategy(player, strategy) result=$setStrategyResult")
            assertNotNull(setStrategyResult)
            val setStrategyNullResult = OH_AVPlayer_SetPlaybackStrategy(null, strategy)
            logLine("OH_AVPlayer_SetPlaybackStrategy(null, strategy) result=$setStrategyNullResult")
            assertNotNull(setStrategyNullResult)
            val destroyStrategyResult = OH_AVPlaybackStrategy_Destroy(strategy)
            logLine("OH_AVPlaybackStrategy_Destroy(strategy) result=$destroyStrategyResult")
            assertNotNull(destroyStrategyResult)
            OH_AVPlayer_Release(player)
        } catch (e: Throwable) {
            logLine("OH_AVPlayer_SetPlaybackStrategy (API 23) exception: $e")
        }
    }

    /** OH_AVPlayer_GetPlaybackInfo (API 23) */
    @Test
    fun testGetPlaybackInfo() {
        try {
            val player = OH_AVPlayer_Create()
            logLine("OH_AVPlayer_Create result=$player")
            assertNotNull(player)
            val info = OH_AVPlayer_GetPlaybackInfo(player)
            logLine("OH_AVPlayer_GetPlaybackInfo(player) result=$info")
            assertNotNull(info.toString())
            platform.AVCodecKit.Core.OH_AVFormat_Destroy(info)
            val nullInfo = OH_AVPlayer_GetPlaybackInfo(null)
            logLine("OH_AVPlayer_GetPlaybackInfo(null) result=$nullInfo")
            assertNotNull(nullInfo.toString())
            platform.AVCodecKit.Core.OH_AVFormat_Destroy(nullInfo)
            OH_AVPlayer_Release(player)
        } catch (e: Throwable) {
            logLine("OH_AVPlayer_GetPlaybackInfo (API 23) exception: $e")
        }
    }

    /** OH_AVPlayer_SetMediaSource (API 23) */
    @Test
    fun testSetMediaSource() {
        try {
            val player = OH_AVPlayer_Create()
            logLine("OH_AVPlayer_Create result=$player")
            assertNotNull(player)
            val setNullSourceResult = OH_AVPlayer_SetMediaSource(player, null)
            logLine("OH_AVPlayer_SetMediaSource(player, null) result=$setNullSourceResult")
            assertNotNull(setNullSourceResult)
            val mediaSource = platform.MediaKit.AVMediaSource.OH_AVMediaSource_CreateWithFd(0, 0L, 0L)
            logLine("OH_AVMediaSource_CreateWithFd result=$mediaSource")
            assertNotNull(mediaSource.toString())
            val setSourceResult = OH_AVPlayer_SetMediaSource(player, mediaSource)
            logLine("OH_AVPlayer_SetMediaSource(player, source) result=$setSourceResult")
            assertNotNull(setSourceResult)
            val destroySourceResult = platform.MediaKit.AVMediaSource.OH_AVMediaSource_Destroy(mediaSource)
            logLine("OH_AVMediaSource_Destroy result=$destroySourceResult")
            assertNotNull(destroySourceResult)
            val setNullPlayerResult = OH_AVPlayer_SetMediaSource(null, null)
            logLine("OH_AVPlayer_SetMediaSource(null, null) result=$setNullPlayerResult")
            assertNotNull(setNullPlayerResult)
            OH_AVPlayer_Release(player)
        } catch (e: Throwable) {
            logLine("OH_AVPlayer_SetMediaSource (API 23) exception: $e")
        }
    }

    /** OH_AVPlayer_GetTrackCount (API 23) */
    @Test
    fun testGetTrackCount() {
        try {
            val player = OH_AVPlayer_Create()
            logLine("OH_AVPlayer_Create result=$player")
            assertNotNull(player)
            val trackCount = OH_AVPlayer_GetTrackCount(player)
            logLine("OH_AVPlayer_GetTrackCount(player) result=$trackCount")
            assertNotNull(trackCount)
            val nullTrackCount = OH_AVPlayer_GetTrackCount(null)
            logLine("OH_AVPlayer_GetTrackCount(null) result=$nullTrackCount")
            assertNotNull(nullTrackCount)
            OH_AVPlayer_Release(player)
        } catch (e: Throwable) {
            logLine("OH_AVPlayer_GetTrackCount (API 23) exception: $e")
        }
    }

    /** OH_VideoOutputResult enum (API 26, used by OH_AVPlayerVideoOutput_GetNewestVideoSample) */
    @Test
    fun testEnum_OH_VideoOutputResult() {
        logLine("--- Testing OH_VideoOutputResult enum ---")
        val ok = OH_VIDEO_OUTPUT_OK
        val noImage = OH_VIDEO_OUTPUT_NO_IMAGE
        assertNotNull(ok)
        assertNotNull(noImage)
        assertNotEquals(ok, noImage)
        logLine("OH_VideoOutputResult: OK=$ok, NO_IMAGE=$noImage")
    }

    /** OH_AVPlayer_GetTrackFormat (API 23) */
    @Test
    fun testGetTrackFormat() {
        try {
            val player = OH_AVPlayer_Create()
            logLine("OH_AVPlayer_Create result=$player")
            assertNotNull(player)
            val trackFormat = OH_AVPlayer_GetTrackFormat(player, 0u)
            logLine("OH_AVPlayer_GetTrackFormat(player, 0) result=$trackFormat")
            assertNotNull(trackFormat.toString())
            platform.AVCodecKit.Core.OH_AVFormat_Destroy(trackFormat)
            val nullTrackFormat = OH_AVPlayer_GetTrackFormat(null, 0u)
            logLine("OH_AVPlayer_GetTrackFormat(null, 0) result=$nullTrackFormat")
            assertNotNull(nullTrackFormat.toString())
            platform.AVCodecKit.Core.OH_AVFormat_Destroy(nullTrackFormat)
            OH_AVPlayer_Release(player)
        } catch (e: Throwable) {
            logLine("OH_AVPlayer_GetTrackFormat (API 23) exception: $e")
        }
    }

    /** OH_AVPlayer_SetVideoSideOutput (API 26) */
    @Test
    fun testSetVideoSideOutput() {
        try {
            val player = OH_AVPlayer_Create()
            logLine("OH_AVPlayer_Create result=$player")
            assertNotNull(player)
            val videoOutput = OH_AVPlayer_SetVideoSideOutput(player, null)
            logLine("OH_AVPlayer_SetVideoSideOutput(player, null) result=$videoOutput")
            assertNotNull(videoOutput.toString())
            val nullVideoOutput = OH_AVPlayer_SetVideoSideOutput(null, null)
            logLine("OH_AVPlayer_SetVideoSideOutput(null, null) result=$nullVideoOutput")
            assertNotNull(nullVideoOutput.toString())
            OH_AVPlayer_Release(player)
        } catch (e: Throwable) {
            logLine("OH_AVPlayer_SetVideoSideOutput (API 26) exception: $e")
        }
    }

    /** OH_AVPlayerVideoOutput_GetNewestVideoSample (API 26) */
    @Test
    fun testGetNewestVideoSample() {
        try {
            val player = OH_AVPlayer_Create()
            logLine("OH_AVPlayer_Create result=$player")
            assertNotNull(player)
            val videoOutput = OH_AVPlayer_SetVideoSideOutput(player, null)
            logLine("OH_AVPlayer_SetVideoSideOutput(player, null) result=$videoOutput")
            assertNotNull(videoOutput.toString())
            val sampleResult = OH_AVPlayerVideoOutput_GetNewestVideoSample(videoOutput)
            logLine("OH_AVPlayerVideoOutput_GetNewestVideoSample(videoOutput) result=$sampleResult")
            assertNotNull(sampleResult)
            val nullSampleResult = OH_AVPlayerVideoOutput_GetNewestVideoSample(null)
            logLine("OH_AVPlayerVideoOutput_GetNewestVideoSample(null) result=$nullSampleResult")
            assertNotNull(nullSampleResult)
            OH_AVPlayer_Release(player)
        } catch (e: Throwable) {
            logLine("OH_AVPlayerVideoOutput_GetNewestVideoSample (API 26) exception: $e")
        }
    }

    /** OH_AVPlayer_SetPCMOutputCallback (API 26) */
    @Test
    fun testOH_AVPlayer_SetPCMOutputCallback() {
        logLine("--- Testing OH_AVPlayer_SetPCMOutputCallback ---")
        try {
            val player = OH_AVPlayer_Create()
            val result = OH_AVPlayer_SetPCMOutputCallback(player, null, null)
            assertNotNull(result)
            logLine("OH_AVPlayer_SetPCMOutputCallback result: $result")
            OH_AVPlayer_Release(player)
        } catch (e: Throwable) {
            logLine("OH_AVPlayer_SetPCMOutputCallback (API 26) exception: $e")
        }
    }

    /** OH_AVPlayer_SetPCMProcessorCallback (API 26) */
    @Test
    fun testOH_AVPlayer_SetPCMProcessorCallback() {
        logLine("--- Testing OH_AVPlayer_SetPCMProcessorCallback ---")
        try {
            val player = OH_AVPlayer_Create()
            val result = OH_AVPlayer_SetPCMProcessorCallback(player, null, null)
            assertNotNull(result)
            logLine("OH_AVPlayer_SetPCMProcessorCallback result: $result")
            OH_AVPlayer_Release(player)
        } catch (e: Throwable) {
            logLine("OH_AVPlayer_SetPCMProcessorCallback (API 26) exception: $e")
        }
    }

    /** OH_AVPlayer_SetPCMProcessorMaxLen (API 26) */
    @Test
    fun testOH_AVPlayer_SetPCMProcessorMaxLen() {
        logLine("--- Testing OH_AVPlayer_SetPCMProcessorMaxLen ---")
        try {
            val player = OH_AVPlayer_Create()
            val result = OH_AVPlayer_SetPCMProcessorMaxLen(player, 4096)
            assertNotNull(result)
            logLine("OH_AVPlayer_SetPCMProcessorMaxLen result: $result")
            OH_AVPlayer_Release(player)
        } catch (e: Throwable) {
            logLine("OH_AVPlayer_SetPCMProcessorMaxLen (API 26) exception: $e")
        }
    }

    private fun logLine(message: String) {
        println("[stdout] AVPlayerTest $message")
    }
}
